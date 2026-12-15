package com.yourname.gst;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Security configuration for the GST Invoice Processor.
 * Contains:
 * 1. ShopContext - resolves the current shop from the logged-in SHOP user (session)
 * 2. UserShopResolver - looks up a shopkeeper's active shop by username
 * 3. CsrfCookieFilter - makes sure the XSRF-TOKEN cookie is issued
 * 4. SecurityConfig - form login, role-based redirect, route rules, admin seeding
 */
public class Security {

    /**
     * Holds the current shop for the request. Resolved from the session's SHOP user,
     * cached per request in a ThreadLocal.
     */
    public static class ShopContext {
        private static final ThreadLocal<Models.Shop> currentShop = new ThreadLocal<>();

        /** Set once at startup so static callers can reach the resolver. */
        public static UserShopResolver userShopResolver;

        public static void setShop(Models.Shop shop) {
            currentShop.set(shop);
        }

        /**
         * Returns the shop for the current request, or null when there is no active SHOP session
         * (callers respond 401).
         */
        public static Models.Shop getShop() {
            Models.Shop cached = currentShop.get();
            if (cached != null) {
                return cached;
            }
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()
                    || auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_SHOP"))) {
                return null;
            }
            if (userShopResolver == null) {
                return null;
            }
            Models.Shop shop = userShopResolver.resolveShop(auth.getName());
            if (shop != null) {
                currentShop.set(shop);
            }
            return shop;
        }

        public static void clear() {
            currentShop.remove();
        }
    }

    /** Resolves a shopkeeper username to its active shop. */
    @Component
    public static class UserShopResolver {
        private final UserRepository userRepository;

        public UserShopResolver(UserRepository userRepository) {
            this.userRepository = userRepository;
            ShopContext.userShopResolver = this;
        }

        public Models.Shop resolveShop(String username) {
            return userRepository.findByUsername(username)
                    .filter(u -> "SHOP".equals(u.getRole()) && u.isActive()
                            && u.getShop() != null && u.getShop().isActive())
                    .map(Models.AppUser::getShop)
                    .orElse(null);
        }
    }

    /**
     * Filter to ensure XSRF-TOKEN cookie is set for admin pages.
     * Touching the CSRF token forces the cookie to be generated.
     */
    public static class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
                throws ServletException, IOException {
            CsrfToken csrf = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (csrf != null) {
                csrf.getToken(); // Forces cookie generation
            }
            filterChain.doFilter(request, response);
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            String path = request.getRequestURI();
            // Issue the XSRF-TOKEN cookie on every page (admin and shop), so forms can post logout/actions
            return false;
        }
    }

    /**
     * Security configuration for HTTP endpoints.
     * - Public: /api/ping, /, /app.html, /app.js, /admin.html, /admin-login.html, /favicon.ico
     * - /api/**: requires ROLE_SHOP (session login)
     * - /admin/**, /admin-api/**: requires ROLE_ADMIN (session login)
     * - Everything else: denied
     */
    @Configuration
    public static class SecurityConfig {

        @Value("${app.admin.username:}")
        private String adminUsername;

        @Bean
        public CsrfCookieFilter csrfCookieFilter() {
            return new CsrfCookieFilter();
        }

        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfCookieFilter csrfCookieFilter,
                                                       AuthenticationSuccessHandler roleBasedSuccessHandler) throws Exception {
            CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
            csrfHandler.setCsrfRequestAttributeName("_csrf");

            http
                .csrf(csrf -> csrf
                    .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                    .csrfTokenRequestHandler(csrfHandler)
                    .ignoringRequestMatchers("/api/**")
                )
                .authorizeHttpRequests(authz -> authz
                    .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                    .requestMatchers("/api/ping", "/", "/app.html", "/app.js", "/style.css", "/admin.html", "/admin-login.html", "/favicon.ico", "/error").permitAll()
                    .requestMatchers("/api/**").hasRole("SHOP")
                    .requestMatchers("/admin/**", "/admin-api/**").hasRole("ADMIN")
                    .anyRequest().denyAll()
                )
                .formLogin(form -> form
                    .loginPage("/admin-login.html")
                    .loginProcessingUrl("/admin-login")
                    .successHandler(roleBasedSuccessHandler)
                    .failureHandler(customAuthenticationFailureHandler())
                    .permitAll()
                )
                .logout(logout -> logout
                    .logoutUrl("/admin-logout")
                    .logoutSuccessUrl("/admin-login.html?logout")
                    .permitAll()
                )
                .addFilterBefore(csrfCookieFilter, org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                    .authenticationEntryPoint((request, response, authException) -> {
                        String path = request.getRequestURI();
                        if (path.startsWith("/admin-api")) {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"error\":\"Unauthorized\"}");
                        } else if (path.startsWith("/admin")) {
                            response.sendRedirect("/admin-login.html");
                        } else {
                            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
                        }
                    })
                );

            return http.build();
        }

        @Bean
        public UserDetailsService userDetailsService(UserRepository userRepository) {
            return username -> {
                Models.AppUser appUser = userRepository.findByUsername(username)
                        .filter(Models.AppUser::isActive)
                        .orElseThrow(() -> new UsernameNotFoundException("User not found"));

                boolean disabled = "SHOP".equals(appUser.getRole())
                        && (appUser.getShop() == null || !appUser.getShop().isActive());

                return User.builder()
                        .username(appUser.getUsername())
                        .password(appUser.getPasswordHash())
                        .roles(appUser.getRole())
                        .disabled(disabled)
                        .build();
            };
        }

        /** After login: ADMIN goes to the admin page, SHOP goes to the shop page. */
        @Bean
        public AuthenticationSuccessHandler roleBasedSuccessHandler() {
            return (request, response, authentication) -> {
                boolean isAdmin = authentication.getAuthorities().stream()
                        .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
                response.sendRedirect(isAdmin ? "/admin.html" : "/app.html");
            };
        }

        @Bean
        public AuthenticationFailureHandler customAuthenticationFailureHandler() {
            return (request, response, exception) -> {
                String redirectUrl = "/admin-login.html?error=invalid";
                if (exception instanceof DisabledException) {
                    redirectUrl = "/admin-login.html?error=disabled";
                } else if (exception instanceof BadCredentialsException
                        || exception instanceof UsernameNotFoundException) {
                    redirectUrl = "/admin-login.html?error=invalid";
                }
                response.sendRedirect(redirectUrl);
            };
        }

        /**
         * Seeds the first admin from APP_ADMIN_USERNAME and APP_ADMIN_PASSWORD when the
         * users table has no such admin. The password is BCrypt-hashed and never stored in plain text.
         */
        @Bean
        public org.springframework.boot.CommandLineRunner seedAdminUser(UserRepository userRepository,
                                                                       PasswordEncoder passwordEncoder,
                                                                       @Value("${app.admin.username:}") String adminUsername,
                                                                       @Value("${app.admin.password:}") String adminPassword) {
            return args -> {
                if (adminUsername == null || adminUsername.isBlank()) {
                    return;
                }
                if (userRepository.findByUsername(adminUsername).isPresent()) {
                    return;
                }
                if (adminPassword == null || adminPassword.isBlank()) {
                    System.err.println("WARN: no admin user in users table and APP_ADMIN_PASSWORD is empty. Set APP_ADMIN_PASSWORD and restart to create the admin.");
                    return;
                }
                Models.AppUser admin = new Models.AppUser();
                admin.setUsername(adminUsername);
                admin.setPasswordHash(passwordEncoder.encode(adminPassword));
                admin.setName("Administrator");
                admin.setRole("ADMIN");
                admin.setActive(true);
                userRepository.save(admin);
                System.out.println("Created admin user: " + adminUsername);
            };
        }

        @Bean
        public UserShopResolver userShopResolver(UserRepository userRepository) {
            return new UserShopResolver(userRepository);
        }

        @Bean
        public PasswordEncoder passwordEncoder() {
            return PasswordEncoderFactories.createDelegatingPasswordEncoder();
        }
    }
}
