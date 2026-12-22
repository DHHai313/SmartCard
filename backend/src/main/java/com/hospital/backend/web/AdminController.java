package com.hospital.backend.web;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.card.CommandService;
import com.hospital.backend.security.Actor;
import com.hospital.backend.view.ViewService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    public record CardAction(String patientCode, long stationId, String reason) {
    }

    public record NewAccount(String username, String fullName, String role) {
    }

    public record ActiveFlag(boolean active) {
    }

    private final CommandService commands;
    private final AccountService accounts;
    private final ViewService views;

    public AdminController(CommandService commands, AccountService accounts, ViewService views) {
        this.commands = commands;
        this.accounts = accounts;
        this.views = views;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return views.dashboard();
    }

    @GetMapping("/failed-commands")
    public List<Map<String, Object>> failedCommands() {
        return views.failedCommands();
    }

    @GetMapping("/cards/{patientCode}/history")
    public List<Map<String, Object>> cardHistory(@PathVariable("patientCode") String code) {
        return views.cardHistory(code);
    }

    @GetMapping("/pending-cards")
    public List<Map<String, Object>> pending() {
        return views.withoutCard();
    }

    /** Cấp lần đầu thì reason để trống, cấp lại thì bắt buộc. */
    @PostMapping("/cards/issue")
    public Map<String, Long> issue(@RequestBody CardAction r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.issue(r.patientCode(), r.stationId(), r.reason(), me.id(), me.username()));
    }

    @PostMapping("/cards/reset-pin")
    public Map<String, Long> resetPin(@RequestBody CardAction r, @AuthenticationPrincipal Actor me) {
        return Map.of("commandId", commands.resetPin(r.patientCode(), r.stationId(), r.reason(), me.id(), me.username()));
    }

    @PostMapping("/cards/{patientCode}/unlock")
    public void unlock(@PathVariable("patientCode") String code, @AuthenticationPrincipal Actor me) {
        commands.setLocked(code, false, me.username());
    }

    @GetMapping("/accounts")
    public List<Map<String, Object>> accounts() {
        return views.accounts();
    }

    @PostMapping("/accounts")
    public Map<String, String> create(@RequestBody NewAccount r, @AuthenticationPrincipal Actor me) {
        return Map.of("tempPassword", accounts.createStaff(r.username(), r.fullName(), r.role(), me.username()));
    }

    @PostMapping("/accounts/{username}/password")
    public Map<String, String> reset(@PathVariable("username") String username, @AuthenticationPrincipal Actor me) {
        return Map.of("tempPassword", accounts.resetPassword(username, false, me.username()));
    }

    @PostMapping("/accounts/{username}/status")
    public void setAccountStatus(@PathVariable("username") String username, @RequestBody ActiveFlag body,
                                 @AuthenticationPrincipal Actor me) {
        accounts.setActive(username, body != null && body.active(), me.username());
    }

    @GetMapping("/audit")
    public List<Map<String, Object>> audit(
            @RequestParam(value = "before", defaultValue = "9223372036854775807") long before,
            @RequestParam(value = "actor", required = false) String actor,
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "target", required = false) String target,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return views.audit(before, actor, action, target, from, to);
    }
}
