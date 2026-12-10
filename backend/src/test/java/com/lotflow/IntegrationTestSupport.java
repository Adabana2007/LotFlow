package com.lotflow;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.UserDO;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.entity.enums.DomainEnums.RoleCode;
import com.lotflow.entity.enums.DomainEnums.UserStatus;
import com.lotflow.mapper.DatabaseTimeMapper;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.mapper.UserMapper;
import com.lotflow.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 集成测试共享基类：启动单例 Testcontainers（PostgreSQL 18.6 + Redis 7.4）与 WireMock 服务，
 * 所有核心业务测试复用同一套 Spring 上下文与 Flyway 初始化库。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
public abstract class IntegrationTestSupport {

    private static final AtomicLong PHONE_SEQ = new AtomicLong(13910000000L);

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("postgres:18.6"))
            .withDatabaseName("lotflow_test")
            .withUsername("lotflow")
            .withPassword("lotflow");

    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>(
            DockerImageName.parse("redis:7.4-alpine"))
            .withExposedPorts(6379);

    protected static final WireMockServer AI_WIREMOCK = new WireMockServer(
            WireMockConfiguration.wireMockConfig().dynamicPort());

    static {
        POSTGRES.start();
        REDIS.start();
        AI_WIREMOCK.start();
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.username", () -> "");
        registry.add("spring.data.redis.password", () -> "");
        registry.add("lotflow.ai.service.base-url", AI_WIREMOCK::baseUrl);
    }

    @Autowired
    protected UserMapper userMapper;

    @Autowired
    protected ListingMapper listingMapper;

    @Autowired
    protected WalletService walletService;

    @Autowired
    protected DatabaseTimeMapper databaseTimeMapper;

    @BeforeEach
    void resetWireMock() {
        AI_WIREMOCK.resetAll();
    }

    /**
     * 创建已开户并完成初始充值的测试用户。
     *
     * @param displayName 展示昵称
     * @param balance     初始充值金额（可为 0）
     * @return 新建用户 ID
     */
    protected long createUserWithWallet(String displayName, BigDecimal balance) {
        String phone = Long.toString(PHONE_SEQ.incrementAndGet());
        UserDO user = new UserDO();
        user.setUsername("u_" + phone);
        user.setPhone(phone);
        user.setPasswordHash("{noop}TestPass123!");
        user.setDisplayName(displayName);
        user.setRoleCode(RoleCode.USER);
        user.setStatus(UserStatus.ACTIVE);
        user.setChatEnabled(true);
        user.setCompletedReviewCount(0);
        user.setCreditScore(100);
        user.setNotifyAuctionEnding(true);
        user.setNotifyOrderPayment(true);
        user.setNotifyMessages(true);
        user.setTwoFactorEnabled(false);
        userMapper.insert(user);

        walletService.createUserAccount(user.getId());
        if (balance != null && balance.signum() > 0) {
            walletService.recharge(user.getId(), balance, "test:init:" + UUID.randomUUID());
        }
        return user.getId();
    }

    /**
     * 直接插入一条指定状态的测试拍品记录。
     */
    protected ListingDO insertListing(long sellerId, ListingStatus status,
                                      BigDecimal startPrice, BigDecimal seckillPrice, BigDecimal shopPrice) {
        OffsetDateTime now = databaseTimeMapper.now();
        ListingDO listing = new ListingDO();
        listing.setSellerId(sellerId);
        listing.setTitle("测试拍品-" + UUID.randomUUID().toString().substring(0, 8));
        listing.setDescription("集成测试用高成色相机机身及原装镜头，功能完好。");
        listing.setCategoryCode("DIGITAL_AUDIO");
        listing.setConditionCode("LIKE_NEW");
        listing.setDefects("边角轻微正常使用痕迹");
        listing.setStartPrice(startPrice);
        listing.setSeckillPrice(seckillPrice);
        listing.setShopPrice(shopPrice);
        listing.setDurationHours(24);
        listing.setScheduledStart(now.plusHours(1));
        listing.setAutoDowngrade(seckillPrice != null && shopPrice != null);
        listing.setChatEnabled(true);
        listing.setStatus(status);
        listing.setImagesJson("[]");
        listing.setVersion(0L);
        listingMapper.insert(listing);
        return listing;
    }

    /**
     * 创建符合阿里巴巴编码规约的显式有界并发测试线程池。
     */
    protected ThreadPoolExecutor newBoundedExecutor(int threads, String prefix) {
        AtomicInteger idx = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + idx.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                threads,
                threads,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(threads * 2),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }
}
