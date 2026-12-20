package com.hospital.backend.web;

import com.hospital.backend.account.AccountService;
import com.hospital.backend.security.Actor;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record Login(String username, String password) {
    }

    public record Session(String token, String username, String role, boolean mustChangePassword) {
    }

    public record NewPassword(String oldPassword, String newPassword) {
    }

    private final AccountService accounts;
    private final JwtEncoder encoder;

    public AuthController(AccountService accounts, JwtEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @PostMapping("/login")
    public Session login(@RequestBody Login r) {
        Actor who = accounts.login(r.username(), r.password());
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject(who.username())
                .issuedAt(now).expiresAt(now.plus(2, ChronoUnit.HOURS)).build();
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Session(token, who.username(), who.role(), who.mustChangePassword());
    }

    @PostMapping("/password")
    public void change(@RequestBody NewPassword r, @AuthenticationPrincipal Actor me) {
        accounts.changePassword(me, r.oldPassword(), r.newPassword());
    }
}
