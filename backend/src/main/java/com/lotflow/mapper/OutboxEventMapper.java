package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.OutboxEventDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 事务发件箱事件持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface OutboxEventMapper extends BaseMapper<OutboxEventDO> {

    /** PENDING 和 FAILED 都应计入积压指标，运维需要同时看到未发送和等待重试的事件。 */
    @Select("""
            select count(1)
            from outbox_event
            where status in ('PENDING', 'FAILED')
            """)
    long countPending();

    /** 多实例中继用 FOR UPDATE SKIP LOCKED 抢占可发送事件，避免同一事件被多个实例并发发布。 */
    @Select("""
            select id, event_type, aggregate_type, aggregate_id, payload, status,
                   available_at, published_at, retry_count, last_error,
                   create_time, update_time
            from outbox_event
            where status in ('PENDING', 'FAILED')
              and available_at <= statement_timestamp()
            order by id
            limit #{limit}
            for update skip locked
            """)
    List<OutboxEventDO> selectReady(@Param("limit") int limit);
}
