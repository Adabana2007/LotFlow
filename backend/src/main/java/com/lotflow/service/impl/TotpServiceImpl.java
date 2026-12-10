package com.lotflow.service.impl;

import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.entity.UserDO;
import com.lotflow.mapper.UserMapper;
import com.lotflow.security.AuthCryptoProperties;
import com.lotflow.service.TwoFactorService;
import com.lotflow.vo.TotpSetupVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;

/** 按 RFC 6238 生成和验证六位 TOTP，并以 AES-GCM 加密保存种子。 */
@Service
@RequiredArgsConstructor
public class TotpServiceImpl implements TwoFactorService {

    private static final int SECRET_BYTES = 20;
    private static final int TIME_STEP_SECONDS = 30;
    private static final int DIGITS = 6;
    private static final int CLOCK_DRIFT_STEPS = 1;
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthCryptoProperties authCryptoProperties;

    @Transactional(rollbackFor = Exception.class)
    @Override
    public TotpSetupVO beginSetup(long userId) {
        UserDO user = requireUserForUpdate(userId);
        if (Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
            throw new BusinessException(ResultCode.CONFLICT, "二次验证已经启用");
        }
        byte[] secret = new byte[SECRET_BYTES];
        SECURE_RANDOM.nextBytes(secret);
        String encoded = base32Encode(secret);
        user.setTwoFactorSecret(encrypt(encoded));
        userMapper.updateById(user);
        String label = URLEncoder.encode("LotFlow:" + user.getUsername(), StandardCharsets.UTF_8);
        String issuer = URLEncoder.encode("LotFlow", StandardCharsets.UTF_8);
        return new TotpSetupVO(encoded, "otpauth://totp/" + label
                + "?secret=" + encoded + "&issuer=" + issuer + "&digits=6&period=30");
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void confirmSetup(long userId, String code) {
        UserDO user = requireUserForUpdate(userId);
        if (Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
            throw new BusinessException(ResultCode.CONFLICT, "二次验证已经启用");
        }
        if (user.getTwoFactorSecret() == null || !verify(decrypt(user.getTwoFactorSecret()), code)) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "动态验证码不正确");
        }
        user.setTwoFactorEnabled(true);
        userMapper.updateById(user);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public void disable(long userId, String password, String code) {
        UserDO user = requireUserForUpdate(userId);
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "当前密码不正确");
        }
        if (!Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
            throw new BusinessException(ResultCode.CONFLICT, "二次验证尚未启用");
        }
        if (user.getTwoFactorSecret() == null || !verify(decrypt(user.getTwoFactorSecret()), code)) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "动态验证码不正确");
        }
        user.setTwoFactorEnabled(false);
        user.setTwoFactorSecret(null);
        userMapper.updateById(user);
    }

    @Override
    public void verifyLogin(UserDO user, String code) {
        if (!Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
            return;
        }
        if (code == null || code.isBlank()) {
            throw new BusinessException(ResultCode.TWO_FACTOR_REQUIRED, "请输入动态验证码");
        }
        if (user.getTwoFactorSecret() == null || !verify(decrypt(user.getTwoFactorSecret()), code)) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "动态验证码不正确");
        }
    }

    private boolean verify(String secret, String code) {
        if (code == null || !code.matches("\\d{6}")) {
            return false;
        }
        byte[] key = base32Decode(secret);
        long counter = Instant.now().getEpochSecond() / TIME_STEP_SECONDS;
        for (int offset = -CLOCK_DRIFT_STEPS; offset <= CLOCK_DRIFT_STEPS; offset++) {
            String expected = totp(key, counter + offset);
            if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                    code.getBytes(StandardCharsets.US_ASCII))) {
                return true;
            }
        }
        return false;
    }

    private String totp(byte[] key, long counter) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(counter).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                    | ((hash[offset + 1] & 0xff) << 16)
                    | ((hash[offset + 2] & 0xff) << 8)
                    | (hash[offset + 3] & 0xff);
            int value = binary % (int) Math.pow(10, DIGITS);
            return String.format(Locale.ROOT, "%06d", value);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("TOTP algorithm is unavailable", exception);
        }
    }

    private String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream output = new ByteArrayOutputStream(iv.length + encrypted.length);
            output.writeBytes(iv);
            output.writeBytes(encrypted);
            return "v1:" + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("TOTP secret encryption failed", exception);
        }
    }

    private String decrypt(String stored) {
        try {
            if (!stored.startsWith("v1:")) {
                throw new IllegalStateException("Unsupported TOTP secret format");
            }
            byte[] value = Base64.getDecoder().decode(stored.substring(3));
            if (value.length <= GCM_IV_BYTES) {
                throw new IllegalStateException("Invalid TOTP secret payload");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey(),
                    new GCMParameterSpec(GCM_TAG_BITS, value, 0, GCM_IV_BYTES));
            byte[] plaintext = cipher.doFinal(value, GCM_IV_BYTES, value.length - GCM_IV_BYTES);
            return new String(plaintext, StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new IllegalStateException("TOTP secret decryption failed", exception);
        }
    }

    private SecretKeySpec encryptionKey() {
        String secret = authCryptoProperties.totpEncryptionSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "LOTFLOW_TOTP_ENCRYPTION_SECRET must contain at least 32 bytes");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] key = digest.digest(("lotflow-totp|" + secret)
                    .getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(key, "AES");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("TOTP encryption key derivation failed", exception);
        }
    }

    private UserDO requireUserForUpdate(long userId) {
        UserDO user = userMapper.selectByIdForUpdate(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private String base32Encode(byte[] bytes) {
        StringBuilder result = new StringBuilder((bytes.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsLeft = 0;
        for (byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                result.append(ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1f));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            result.append(ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1f));
        }
        return result.toString();
    }

    private byte[] base32Decode(String value) {
        String normalized = value == null ? "" : value.replace("=", "").toUpperCase(Locale.ROOT);
        ByteArrayOutputStream output = new ByteArrayOutputStream(normalized.length() * 5 / 8);
        int buffer = 0;
        int bitsLeft = 0;
        for (int index = 0; index < normalized.length(); index++) {
            int decoded = ALPHABET.indexOf(normalized.charAt(index));
            if (decoded < 0) {
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "二次验证密钥格式损坏");
            }
            buffer = (buffer << 5) | decoded;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                output.write((buffer >> (bitsLeft - 8)) & 0xff);
                bitsLeft -= 8;
            }
        }
        return output.toByteArray();
    }
}
