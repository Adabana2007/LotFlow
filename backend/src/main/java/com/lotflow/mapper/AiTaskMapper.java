package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.AiTaskDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * AI 任务审计与可恢复状态持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface AiTaskMapper extends BaseMapper<AiTaskDO> {

    @Select("""
            <script>
            select id, user_id, listing_id, review_generation, task_type, status,
                   input_summary, output_summary, model_name, prompt_version,
                   prompt_tokens, completion_tokens, latency_ms, trace_id, error_code,
                   create_time, update_time, is_deleted as deleted, version
            from ai_task
            where is_deleted = false
              <if test="cursor != null">and id &lt; #{cursor}</if>
            order by id desc
            limit #{limit}
            </script>
            """)
    List<AiTaskDO> selectPage(@Param("cursor") Long cursor, @Param("limit") int limit);

    /** 查询指定卖家与商品的持久化 AI 任务历史（最新在前）。 */
    @Select("""
            select id, user_id, listing_id, review_generation, task_type, status,
                   input_summary, output_summary, model_name, prompt_version,
                   prompt_tokens, completion_tokens, latency_ms, trace_id, error_code,
                   create_time, update_time, is_deleted as deleted, version
            from ai_task
            where is_deleted = false
              and user_id = #{userId}
              and listing_id = #{listingId}
              and task_type = #{taskType}
            order by id desc
            limit #{limit}
            """)
    List<AiTaskDO> selectByUserListingAndType(@Param("userId") long userId,
                                              @Param("listingId") long listingId,
                                              @Param("taskType") String taskType,
                                              @Param("limit") int limit);

    /** 按输入摘要（如 orderId=123）查询持久化 AI 任务历史（最新在前）。 */
    @Select("""
            select id, user_id, listing_id, review_generation, task_type, status,
                   input_summary, output_summary, model_name, prompt_version,
                   prompt_tokens, completion_tokens, latency_ms, trace_id, error_code,
                   create_time, update_time, is_deleted as deleted, version
            from ai_task
            where is_deleted = false
              and task_type = #{taskType}
              and input_summary = #{inputSummary}
            order by id desc
            limit #{limit}
            """)
    List<AiTaskDO> selectByTypeAndInput(@Param("taskType") String taskType,
                                        @Param("inputSummary") String inputSummary,
                                        @Param("limit") int limit);
}
