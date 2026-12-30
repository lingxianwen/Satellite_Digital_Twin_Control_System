package org.example.satellite.platform;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/auth")
public class PlatformAuthController {
    private final PlatformAccountService accounts;

    public PlatformAuthController(PlatformAccountService accounts) { this.accounts = accounts; }

    @PostMapping("/login")
    public PlatformSession login(@RequestBody Credentials body, HttpServletRequest request) {
        PlatformSession user = accounts.login(body.username(), body.password());
        request.getSession(true);
        request.changeSessionId();
        request.getSession().setAttribute(PlatformSession.KEY, user);
        return user;
    }

    @GetMapping("/session")
    public PlatformSession session(HttpServletRequest request) { return PlatformSession.current(request); }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    @GetMapping("/accounts")
    public List<PlatformAccountService.AccountSummary> list() {
        return accounts.list();
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public void create(@RequestBody NewAccount body) {
        accounts.create(body.username(), body.password(), body.role());
    }

    @PutMapping("/accounts/{username}/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateRole(@PathVariable String username, @RequestBody RoleUpdate body, HttpServletRequest request) {
        accounts.updateRole(username, body.role(), PlatformSession.current(request).username());
    }

    @PutMapping("/accounts/{username}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable String username, @RequestBody PasswordUpdate body) {
        accounts.resetPassword(username, body.password());
    }

    @DeleteMapping("/accounts/{username}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String username, HttpServletRequest request) {
        accounts.delete(username, PlatformSession.current(request).username());
    }

    record Credentials(String username, String password) {}
    record NewAccount(String username, String password, String role) {}
    record RoleUpdate(String role) {}
    record PasswordUpdate(String password) {}
}
