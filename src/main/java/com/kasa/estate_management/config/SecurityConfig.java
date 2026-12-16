package com.kasa.estate_management.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthFilter jwtAuthFilter;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter) {
        this.jwtAuthFilter = jwtAuthFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Public
                // Paybill and Till confirmations from Safaricom; the secret in the address protects them
                // The website's visitor accounts: their own token, never any staff data
                .requestMatchers("/api/v1/site/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/c2b/**").permitAll()
                // Registering addresses with Safaricom and simulating payments: administrators only
                .requestMatchers("/api/v1/payments/c2b/register-urls", "/api/v1/payments/c2b/simulate").hasRole("ADMIN")
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/password-reset/**").permitAll()

                // The public website and the staff app's own files (HTML, CSS and JavaScript hold no data, the API does)
                .requestMatchers(HttpMethod.GET,
                    "/", "/index.html", "/units.html", "/contact.html", "/privacy.html", "/account.html", "/robots.txt",
                    "/favicon.ico", "/site/**",
                    "/app", "/app/", "/app/index.html", "/app/css/**", "/app/js/**").permitAll()

                // What the public website may call, listed one by one
                .requestMatchers(HttpMethod.GET, "/api/v1/public/vacant-units").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/public/photos/*").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/public/enquiries").permitAll()

                // Any logged-in user may ask who they are
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()

                // Changing your own password: any logged-in user
                .requestMatchers("/api/v1/account/**").authenticated()

                // Safaricom calls this without a JWT; the secret in the URL protects it
                .requestMatchers(HttpMethod.POST, "/api/v1/payments/mpesa/callback/**").permitAll()

                // Only admins can create user accounts
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register").hasRole("ADMIN")

                // Billing job triggers: admin only
                .requestMatchers("/api/v1/billing/**").hasRole("ADMIN")

                // Payments: finance staff
                .requestMatchers("/api/v1/payments/**").hasAnyRole("ADMIN", "ACCOUNTANT")

                // Complaints: only managers assign; admins, managers and caretakers work them
                .requestMatchers(HttpMethod.PATCH, "/api/v1/complaints/*/assign")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER")
                .requestMatchers("/api/v1/complaints/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "CARETAKER")

                // Who a complaint can be assigned to
                .requestMatchers("/api/v1/staff/**").hasAnyRole("ADMIN", "PROPERTY_MANAGER")

                // Website enquiries: managers read and answer them, only administrators delete
                .requestMatchers(HttpMethod.DELETE, "/api/v1/enquiries/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/enquiries/**").hasAnyRole("ADMIN", "PROPERTY_MANAGER")

                // Tenant self-service: tenants only ever see their own data
                .requestMatchers("/api/v1/me/**").hasRole("TENANT")

                // Reports: management and finance staff
                .requestMatchers("/api/v1/reports/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "ACCOUNTANT")

                // Meter readings: field staff can record and review them
                .requestMatchers(HttpMethod.POST, "/api/v1/meter-readings")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "CARETAKER")
                .requestMatchers(HttpMethod.GET, "/api/v1/meter-readings")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "CARETAKER")

                // Invoices: read for finance/management, write for admin/accountant
                .requestMatchers(HttpMethod.GET, "/api/v1/invoices/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "ACCOUNTANT")
                .requestMatchers("/api/v1/invoices/**")
                    .hasAnyRole("ADMIN", "ACCOUNTANT")

                // Properties and units: everyone on staff can read, managers can change
                .requestMatchers(HttpMethod.GET, "/api/v1/properties/**", "/api/v1/units/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "ACCOUNTANT", "CARETAKER")
                .requestMatchers("/api/v1/properties/**", "/api/v1/units/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER")

                // Tenants and leases
                .requestMatchers(HttpMethod.GET, "/api/v1/tenants/**", "/api/v1/leases/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER", "ACCOUNTANT")
                .requestMatchers("/api/v1/tenants/**", "/api/v1/leases/**")
                    .hasAnyRole("ADMIN", "PROPERTY_MANAGER")

                // Anything not listed above: admin only
                .anyRequest().hasRole("ADMIN")
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
