package org.example.satellite.platform;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.util.Base64;
import java.util.List;
import java.util.Set;

@Service
public class PlatformAccountService {
    private static final int ROUNDS = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> ROLES = Set.of("admin", "scene_operator", "commander", "viewer");
    private final JdbcTemplate jdbc;

    public PlatformAccountService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record AccountSummary(String username, String role, String createdAt) {}

    List<AccountSummary> list() {
        return jdbc.query("""
                SELECT username, role, created_at FROM platform_account
                ORDER BY CASE role
                    WHEN 'admin' THEN 1
                    WHEN 'scene_operator' THEN 2
                    WHEN 'commander' THEN 3
                    ELSE 4
                END, username ASC
                """, (rs, row) -> {
            Timestamp ts = rs.getTimestamp("created_at");
            return new AccountSummary(
                    rs.getString("username"),
                    rs.getString("role"),
                    ts == null ? "" : ts.toInstant().toString());
        });
    }

    PlatformSession login(String username, String password) {
        if (username == null || username.length() > 64 || password == null || password.length() > 128) {
            throw denied();
        }
        var rows = jdbc.query("SELECT password_hash, role FROM platform_account WHERE username = ?",
                (rs, row) -> new Account(rs.getString("password_hash"), rs.getString("role")), username);
        var account = rows.isEmpty() ? new Account("", "") : rows.get(0);
        byte[] salt = new byte[16];
        byte[] expected = new byte[32];
        boolean known = !rows.isEmpty();
        if (known) {
            try {
                String[] parts = account.hash().split(":", -1);
                salt = Base64.getDecoder().decode(parts[0]);
                expected = Base64.getDecoder().decode(parts[1]);
            } catch (IllegalArgumentException | IndexOutOfBoundsException invalidHash) {
                known = false;
            }
        }
        if (!MessageDigest.isEqual(derive(password, salt), expected) || !known || !ROLES.contains(account.role())) {
            throw denied();
        }
        return new PlatformSession(username, account.role());
    }

    void create(String username, String password, String role) {
        if (username == null || !username.matches("[A-Za-z0-9_.-]{1,64}") || password == null
                || password.length() < 12 || password.length() > 128 || role == null || !ROLES.contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入有效的用户名、12 至 128 位密码和角色");
        }
        String hash = hashPassword(password);
        try {
            jdbc.update("INSERT INTO platform_account (username, password_hash, role) VALUES (?, ?, ?)", username, hash, role);
        } catch (DuplicateKeyException exists) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在");
        }
    }

    void updateRole(String username, String role, String actorUsername) {
        if (username == null || role == null || !ROLES.contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的用户名或角色");
        }
        if (username.equals(actorUsername) && !"admin".equals(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能撤销当前登录管理员自身的管理员角色");
        }
        int updated = jdbc.update("UPDATE platform_account SET role = ? WHERE username = ?", role, username);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "账号不存在");
        }
    }

    void resetPassword(String username, String password) {
        if (username == null || password == null || password.length() < 12 || password.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入 12 至 128 位新密码");
        }
        int updated = jdbc.update("UPDATE platform_account SET password_hash = ? WHERE username = ?",
                hashPassword(password), username);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "账号不存在");
        }
    }

    void delete(String username, String actorUsername) {
        if (username == null || username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的用户名");
        }
        if (username.equals(actorUsername)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能删除当前正在登录的账号");
        }
        int deleted = jdbc.update("DELETE FROM platform_account WHERE username = ?", username);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "账号不存在");
        }
    }

    private static String hashPassword(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(derive(password, salt));
    }

    private static byte[] derive(String password, byte[] salt) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码不正确");
    }

    private record Account(String hash, String role) {}
}
