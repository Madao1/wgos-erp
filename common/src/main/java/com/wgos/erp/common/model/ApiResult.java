package com.wgos.erp.common.model;

import java.time.LocalDateTime;

/**
 * 统一 API 响应
 */
public class ApiResult<T> {

    private boolean ok;
    private String message;
    private T data;
    private LocalDateTime timestamp;

    public ApiResult() { this.timestamp = LocalDateTime.now(); }

    public static <T> ApiResult<T> success(T data) {
        ApiResult<T> r = new ApiResult<>();
        r.ok = true;
        r.message = "ok";
        r.data = data;
        return r;
    }

    public static <T> ApiResult<T> error(String message) {
        ApiResult<T> r = new ApiResult<>();
        r.ok = false;
        r.message = message;
        return r;
    }

    public static <T> ApiResult<T> error(int code, String message) {
        ApiResult<T> r = new ApiResult<>();
        r.ok = false;
        r.message = message;
        return r;
    }

    // getters / setters
    public boolean isOk() { return ok; }
    public void setOk(boolean ok) { this.ok = ok; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public T getData() { return data; }
    public void setData(T data) { this.data = data; }
    public LocalDateTime getTimestamp() { return timestamp; }
}
