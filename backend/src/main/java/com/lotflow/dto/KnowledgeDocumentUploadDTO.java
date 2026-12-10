package com.lotflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 运营后台动态上传知识库 Markdown 文档请求参数。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record KnowledgeDocumentUploadDTO(
        @NotBlank(message = "文件名不能为空")
        @Size(max = 85, message = "文件名不能超过 85 字符")
        String filename,

        @NotBlank(message = "文档正文不能为空")
        @Size(max = 50000, message = "文档正文不能超过 50000 字符")
        String content,

        @Size(max = 32, message = "文档类型长度不合法")
        String documentType,

        Boolean triggerRebuild
) {
}
