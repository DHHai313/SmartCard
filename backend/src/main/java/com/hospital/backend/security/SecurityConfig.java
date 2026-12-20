package com.hospital.backend.security;

import com.hospital.backend.account.AccountService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(11);
    }

    @Bean
    SecretKey jwtKey(@Value("${app.jwt-key}") String key) {
        return new SecretKeySpec(Base64.getDecoder().decode(key), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey) {
        return NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, AccountService accounts) throws Exception {
        return http
                .csrf(c -> c.disable()) // token nằm ở header, không dùng cookie
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/login", "/error").permitAll()
                        .requestMatchers("/api/station/**").permitAll() // StationAuth kiểm khóa trạm
                        .requestMatchers("/api/auth/**").authenticated()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/staff/**").hasRole("STAFF")
                        .requestMatchers("/api/desk/**").hasAnyRole("ADMIN", "STAFF")
                        .requestMatchers("/api/doctor/**").hasRole("DOCTOR")
                        .requestMatchers("/api/me/**").hasRole("PATIENT")
                        .anyRequest().denyAll()) // quên khai báo thì bị chặn, không bị hở
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> {
                            res.setStatus(401);
                            res.setContentType("application/json;charset=UTF-8");
                            res.getOutputStream().write(
                                    "{\"message\":\"Chưa đăng nhập hoặc phiên đã hết hạn\"}"
                                            .getBytes(StandardCharsets.UTF_8));
                        })
                        .accessDeniedHandler((req, res, ex) -> {
                            res.setStatus(403);
                            res.setContentType("application/json;charset=UTF-8");
                            res.getOutputStream().write(
                                    "{\"message\":\"Bạn không có quyền thực hiện thao tác này\"}"
                                            .getBytes(StandardCharsets.UTF_8));
                        }))
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(toActor(accounts))))
                .build();
    }

    /** Vai trò luôn đọc từ CSDL. Chưa đổi mật khẩu tạm thì chưa có vai trò nào. */
    private static Converter<Jwt, AbstractAuthenticationToken> toActor(AccountService accounts) {
        return jwt -> {
            Actor who = accounts.find(jwt.getSubject());
            if (who == null) {
                throw new BadCredentialsException("Tài khoản không còn hoạt động");
            }
            String role = who.mustChangePassword() ? "ROLE_MUST_CHANGE" : "ROLE_" + who.role();
            return new UsernamePasswordAuthenticationToken(who, jwt, List.of(new SimpleGrantedAuthority(role)));
        };
    }
}
