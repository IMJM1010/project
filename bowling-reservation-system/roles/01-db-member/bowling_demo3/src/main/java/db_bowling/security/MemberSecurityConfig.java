package db_bowling.security;

import db_bowling.common.BusinessException;
import db_bowling.domain.Member;
import db_bowling.service.MemberService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.*;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration
@EnableMethodSecurity
public class MemberSecurityConfig {
    @Bean
    AuthenticationProvider memberAuthentication(MemberService members) {
        return new AuthenticationProvider() {
            @Override
            public Authentication authenticate(Authentication request) {
                try {
                    Member member = members.login(request.getName(), (String) request.getCredentials());
                    return UsernamePasswordAuthenticationToken.authenticated(member.getMemberId(), null,
                            AuthorityUtils.createAuthorityList("ROLE_" + member.getRole()));
                } catch (BusinessException e) {
                    throw new BadCredentialsException("로그인 정보를 확인하세요.", e);
                }
            }

            @Override
            public boolean supports(Class<?> type) {
                return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
            }
        };
    }

    @Bean
    SecurityFilterChain memberSecurity(HttpSecurity http, MemberService members) throws Exception {
        var api = PathPatternRequestMatcher.pathPattern("/api/**");
        var login = new LoginUrlAuthenticationEntryPoint("/members/login");
        return http.authorizeHttpRequests(routes -> routes
                .requestMatchers("/members/login", "/members/new", "/css/**", "/error").permitAll()
                .requestMatchers(HttpMethod.POST, "/members").permitAll()
                .requestMatchers("/lanes/**", "/usages/**", "/members/noshow/**").access((auth, ctx) ->
                        new AuthorizationDecision(currentAccount(auth.get(), members, true)))
                .anyRequest().access((auth, ctx) ->
                        new AuthorizationDecision(currentAccount(auth.get(), members, false))))
                .formLogin(form -> form.loginPage("/members/login").usernameParameter("loginId")
                        .successHandler((req, res, auth) -> {
                            req.getSession().setAttribute("memberId", auth.getPrincipal());
                            res.sendRedirect(req.getContextPath() + "/members");
                        }).failureUrl("/members/login?error"))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((req, res, ex) -> {
                    if (api.matches(req)) {
                        res.setStatus(403);
                        res.setContentType("application/json;charset=UTF-8");
                        res.getWriter().write("{\"code\":\"FORBIDDEN\",\"message\":\"로그인이 필요합니다.\"}");
                    } else {
                        login.commence(req, res, ex);
                    }
                }))
                .logout(logout -> logout.logoutSuccessUrl("/members/login"))
                .build();
    }

    private boolean currentAccount(Authentication auth, MemberService members, boolean adminOnly) {
        if (!(auth.getPrincipal() instanceof Long memberId)) return false;
        try {
            String role = members.getValidatedMember(memberId).getRole();
            return (!adminOnly || "ADMIN".equals(role))
                    && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
        } catch (BusinessException e) {
            return false;
        }
    }
}
