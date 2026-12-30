package org.example.satellite.platform;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record PlatformSession(String username, String role) {
    static final String KEY = PlatformSession.class.getName();

    public static PlatformSession current(HttpServletRequest request) {
        PlatformSession user = from(request.getSession(false));
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return user;
    }

    public static PlatformSession from(HttpSession session) {
        try {
            return session != null && session.getAttribute(KEY) instanceof PlatformSession user ? user : null;
        } catch (IllegalStateException expired) {
            return null;
        }
    }

    public boolean admin() { return "admin".equals(role); }

    public boolean canOperateScene() { return admin() || "scene_operator".equals(role); }

    public boolean canCommand() { return admin() || "commander".equals(role); }
}
