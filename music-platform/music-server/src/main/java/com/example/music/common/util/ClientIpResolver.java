package com.example.music.common.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 解析客户端 IP。
 * <p>
 * 仅当 TCP 直连来源是本机回环（即请求来自同机 Nginx）时才信任代理头，
 * 避免后端直接暴露时客户端伪造 X-Real-IP / X-Forwarded-For 绕过按 IP 的限流。
 */
public final class ClientIpResolver {

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String remote = request.getRemoteAddr();
        if (!isLoopback(remote)) {
            return remote == null ? "unknown" : remote;
        }
        String realIp = request.getHeader("X-Real-IP");
        if (isUsable(realIp)) {
            return realIp.trim();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (isUsable(forwarded)) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return remote == null ? "unknown" : remote;
    }

    private static boolean isUsable(String value) {
        return value != null && !value.isBlank() && !"unknown".equalsIgnoreCase(value.trim());
    }

    private static boolean isLoopback(String addr) {
        return "127.0.0.1".equals(addr)
                || "::1".equals(addr)
                || "0:0:0:0:0:0:0:1".equals(addr);
    }
}
