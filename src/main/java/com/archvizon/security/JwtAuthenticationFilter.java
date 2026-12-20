package com.archvizon.security;

import com.archvizon.dto.response.ErrorResponse;
import com.archvizon.entity.User;
import com.archvizon.entity.Workspace;
import com.archvizon.repository.UserRepository;
import com.archvizon.repository.WorkspaceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_COOKIE_NAME = "archvizon_token";

    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(
        @NonNull HttpServletRequest request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            String jwt = getJwtFromRequest(request);

            if (StringUtils.hasText(jwt)) {
                Claims claims = tokenProvider.getClaimsFromToken(jwt);
                if (claims != null && tokenProvider.validateToken(jwt)) {
                    Object userIdObj = claims.get("userId");
                    String userId = userIdObj != null ? userIdObj.toString() : claims.getSubject();

                    if (StringUtils.hasText(userId)) {
                        Optional<User> userOptional = userRepository.findById(userId);
                        if (userOptional.isPresent()) {
                            User user = userOptional.get();

                            if (!"ACTIVE".equalsIgnoreCase(user.getAccountStatus())) {
                                writeErrorResponse(
                                    response,
                                    HttpServletResponse.SC_FORBIDDEN,
                                    "Account is " + user.getAccountStatus().toLowerCase() + ". Please contact support."
                                );
                                return;
                            }

                            String resolvedWorkspaceId = StringUtils.hasText(user.getWorkspaceId())
                                ? user.getWorkspaceId()
                                : (claims.get("workspaceId") != null ? claims.get("workspaceId").toString() : null);

                            if (StringUtils.hasText(resolvedWorkspaceId)) {
                                Optional<Workspace> wsOpt = workspaceRepository.findById(resolvedWorkspaceId);
                                if (wsOpt.isPresent() && "SUSPENDED".equalsIgnoreCase(wsOpt.get().getStatus())) {
                                    writeErrorResponse(
                                        response,
                                        HttpServletResponse.SC_FORBIDDEN,
                                        "Studio workspace is currently suspended. Please contact support."
                                    );
                                    return;
                                }
                                if (!StringUtils.hasText(user.getWorkspaceId())) {
                                    user.setWorkspaceId(resolvedWorkspaceId);
                                }
                            }

                            UserPrincipal userPrincipal = UserPrincipal.create(user);
                            UsernamePasswordAuthenticationToken authentication =
                                new UsernamePasswordAuthenticationToken(userPrincipal, null, userPrincipal.getAuthorities());
                            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                            SecurityContextHolder.getContext().setAuthentication(authentication);
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Could not set user authentication in security context", ex);
        }

        filterChain.doFilter(request, response);
    }

    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7).trim();
        }

        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (AUTH_COOKIE_NAME.equals(cookie.getName()) && StringUtils.hasText(cookie.getValue())) {
                    return cookie.getValue().trim();
                }
            }
        }

        return null;
    }

    private void writeErrorResponse(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getOutputStream().write(objectMapper.writeValueAsBytes(ErrorResponse.of(message)));
    }
}
