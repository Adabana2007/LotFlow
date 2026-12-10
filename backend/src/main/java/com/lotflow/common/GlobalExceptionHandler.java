package com.lotflow.common;

import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** API 统一异常转换。 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusinessException(BusinessException exception) {
        return problem(exception.getResultCode(), exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("请求参数不合法");
        return problem(ResultCode.INVALID_ARGUMENT, detail);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException exception) {
        return problem(ResultCode.INVALID_ARGUMENT, exception.getMessage());
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class})
    public ProblemDetail handleMissingRequestValue(Exception exception) {
        // 缺失必填请求头、类型不匹配或非法 JSON 均为客户端错误；落到兜底 500 会污染 5xx 告警。
        return problem(ResultCode.INVALID_ARGUMENT, "请求参数格式或必填项不合法");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNotFound(NoResourceFoundException exception) {
        return problem(ResultCode.NOT_FOUND, ResultCode.NOT_FOUND.title());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException exception) {
        return problem(ResultCode.UNAUTHORIZED, ResultCode.UNAUTHORIZED.title());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException exception) {
        return problem(ResultCode.FORBIDDEN, ResultCode.FORBIDDEN.title());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException exception) {
        // 数据库唯一键或约束冲突属于业务并发冲突，只返回 409，不把 SQL 和约束名暴露给客户端。
        log.warn("database constraint rejected request, traceId={}", traceId());
        return problem(ResultCode.CONFLICT, "数据冲突，请刷新后重试");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnknown(Exception exception) {
        // 未预期异常只在服务端记录堆栈和 traceId，响应体仅返回统一错误码，避免泄露内部实现。
        log.error("unexpected error, traceId={}", traceId(), exception);
        return problem(ResultCode.INTERNAL_ERROR, ResultCode.INTERNAL_ERROR.title());
    }

    private ProblemDetail problem(ResultCode code, String detail) {
        // ProblemDetail 同时携带 HTTP 状态、业务 code 和 traceId，前端和排障人员都能定位同一错误。
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
        problem.setTitle(code.title());
        problem.setType(java.net.URI.create("urn:lotflow:error:" + code.code().toLowerCase()));
        problem.setProperty("code", code.code());
        problem.setProperty("traceId", traceId());
        return problem;
    }

    private String traceId() {
        String traceId = MDC.get("traceId");
        return traceId == null ? "" : traceId;
    }
}
