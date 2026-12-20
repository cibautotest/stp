package com.smarttesting.agent;

/** 平台请求失败（网络错误、非 2xx 响应） */
public class PlatformException extends RuntimeException {
    public PlatformException(String message) {
        super(message);
    }

    public PlatformException(String message, Throwable cause) {
        super(message, cause);
    }
}
