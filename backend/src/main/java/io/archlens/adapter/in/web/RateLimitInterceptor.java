package io.archlens.adapter.in.web;

import io.archlens.application.port.in.RateLimitUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * Limits how often one client may start analyses (each can cost an LLM call). The client is
 * the remote address; behind a proxy it comes from X-Forwarded-For via server.forward-headers-strategy.
 */
class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitUseCase limits;

    RateLimitInterceptor(RateLimitUseCase limits) {
        this.limits = limits;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!"POST".equals(request.getMethod())) return true;
        var decision = limits.tryStartAnalysis(request.getRemoteAddr());
        if (decision.allowed()) return true;
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
                + "\"detail\":\"At most " + decision.limit() + " analyses per minute; retry in "
                + decision.retryAfterSeconds() + "s\"}");
        return false;
    }
}
