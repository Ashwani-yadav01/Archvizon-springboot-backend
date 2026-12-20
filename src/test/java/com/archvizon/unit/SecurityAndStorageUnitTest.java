package com.archvizon.unit;

import com.archvizon.config.AppProperties;
import com.archvizon.entity.User;
import com.archvizon.entity.Workspace;
import com.archvizon.exception.BadRequestException;
import com.archvizon.exception.ForbiddenException;
import com.archvizon.repository.*;
import com.archvizon.security.JwtAuthenticationFilter;
import com.archvizon.security.JwtTokenProvider;
import com.archvizon.service.impl.ImageProcessingServiceImpl;
import com.archvizon.service.impl.StorageServiceImpl;
import com.archvizon.util.FileValidationUtil;
import com.archvizon.util.WorkspaceAccessHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class SecurityAndStorageUnitTest {

    @Mock private UserRepository userRepository;
    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private OrganizationRepository organizationRepository;
    @Mock private ProjectRepository projectRepository;

    @TempDir
    Path tempDir;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("JwtAuthenticationFilter ignores query-param tokens and accepts HttpOnly cookie tokens")
    void testJwtFilterCookieAndQueryRejection() throws Exception {
        AppProperties props = new AppProperties();
        JwtTokenProvider tokenProvider = new JwtTokenProvider(props);
        tokenProvider.init();
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(
            tokenProvider, userRepository, workspaceRepository, new ObjectMapper()
        );

        String jwt = tokenProvider.generateToken("user1", "owner@xyz.com", "FIRM_OWNER", "FIRM", "org1", "ws1");
        User activeUser = User.builder()
            .id("user1")
            .email("owner@xyz.com")
            .role("FIRM_OWNER")
            .accountType("FIRM")
            .organizationId("org1")
            .workspaceId("ws1")
            .accountStatus("ACTIVE")
            .build();
        Workspace activeWs = Workspace.builder().id("ws1").status("ACTIVE").build();

        MockHttpServletRequest reqQuery = new MockHttpServletRequest("GET", "/api/v1/projects");
        reqQuery.setParameter("token", jwt);
        MockHttpServletResponse resQuery = new MockHttpServletResponse();
        FilterChain chain1 = mock(FilterChain.class);
        filter.doFilter(reqQuery, resQuery, chain1);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain1, times(1)).doFilter(any(), any());

        when(userRepository.findById("user1")).thenReturn(Optional.of(activeUser));
        when(workspaceRepository.findById("ws1")).thenReturn(Optional.of(activeWs));

        MockHttpServletRequest reqCookie = new MockHttpServletRequest("GET", "/api/v1/projects");
        reqCookie.setCookies(new Cookie("archvizon_token", jwt));
        MockHttpServletResponse resCookie = new MockHttpServletResponse();
        FilterChain chain2 = mock(FilterChain.class);
        filter.doFilter(reqCookie, resCookie, chain2);
        assertEquals(200, resCookie.getStatus());
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain2, times(1)).doFilter(any(), any());
    }

    @Test
    @DisplayName("JwtAuthenticationFilter returns 403 when workspace is SUSPENDED")
    void testSuspendedWorkspaceBlocked() throws Exception {
        AppProperties props = new AppProperties();
        JwtTokenProvider tokenProvider = new JwtTokenProvider(props);
        tokenProvider.init();
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(
            tokenProvider, userRepository, workspaceRepository, new ObjectMapper()
        );
        String jwt = tokenProvider.generateToken("user2", "pm@ws.com", "PROJECT_MANAGER", "FIRM", "org1", "wsSuspended");

        when(userRepository.findById("user2")).thenReturn(Optional.of(User.builder()
            .id("user2").email("pm@ws.com").role("PROJECT_MANAGER").workspaceId("wsSuspended").accountStatus("ACTIVE").build()));
        when(workspaceRepository.findById("wsSuspended")).thenReturn(Optional.of(
            Workspace.builder().id("wsSuspended").status("SUSPENDED").build()));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/projects");
        req.addHeader("Authorization", "Bearer " + jwt);
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);
        assertEquals(403, res.getStatus());
        assertTrue(res.getContentAsString().toLowerCase().contains("suspended"));
        verifyNoInteractions(chain);
    }

    @Test
    @DisplayName("WorkspaceAccessHelper blocks cross-tenant access with 403")
    void testWorkspaceIsolationGuard() {
        WorkspaceAccessHelper helper = new WorkspaceAccessHelper(
            organizationRepository, workspaceRepository, projectRepository, userRepository, mock(MongoTemplate.class)
        );
        User ws1User = User.builder().id("u1").role("PROJECT_MANAGER").workspaceId("ws-1").build();

        assertThrows(ForbiddenException.class, () -> helper.assertWorkspaceAccess(ws1User, "ws-2", "project"));
        assertDoesNotThrow(() -> helper.assertWorkspaceAccess(ws1User, "ws-1", "project"));
    }

    @Test
    @DisplayName("FileValidationUtil verifies magic bytes and blocks spoofing or disallowed extensions")
    void testMagicByteFileValidation() throws Exception {
        byte[] fakePng = new byte[]{0x4D, 0x5A, 0x00, 0x01, 0x02, 0x03};
        MockMultipartFile spoofed = new MockMultipartFile("file", "render.png", "image/png", fakePng);
        assertThrows(BadRequestException.class, () -> FileValidationUtil.validateMultipartFile(spoofed, 50));

        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        MockMultipartFile validPng = new MockMultipartFile("file", "render.png", "image/png", baos.toByteArray());
        assertDoesNotThrow(() -> FileValidationUtil.validateMultipartFile(validPng, 50));
    }

    @Test
    @DisplayName("StorageServiceImpl prevents path traversal in storage keys")
    void testStoragePathTraversalGuard() {
        AppProperties props = new AppProperties();
        props.getUpload().setDir(tempDir.toString());
        StorageServiceImpl storage = new StorageServiceImpl(props);

        assertThrows(BadRequestException.class, () -> storage.getFilePath("../outside/secret.txt"));
        assertThrows(BadRequestException.class, () -> storage.getFilePath("projects/../../etc/passwd"));
    }

    @Test
    @DisplayName("ImageProcessingService generates JPEG thumbnail and escaped diagonal SVG watermark")
    void testImageVariantsAndSvgSanitization() throws Exception {
        AppProperties props = new AppProperties();
        props.getUpload().setDir(tempDir.toString());
        StorageServiceImpl storage = new StorageServiceImpl(props);
        ImageProcessingServiceImpl imgService = new ImageProcessingServiceImpl(storage, mock(AssetRepository.class));

        BufferedImage img = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, 640, 480);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);

        var variants = imgService.processAndSaveVariants(
            baos.toByteArray(), "projects/p1/render.png", "image/png", "render.png", "AV-001"
        );
        assertFalse(variants.thumbnailStorageKey().isBlank());
        assertFalse(variants.watermarkedStorageKey().isBlank());
        assertTrue(storage.fileExists(variants.thumbnailStorageKey()));
        assertTrue(storage.fileExists(variants.watermarkedStorageKey()));

        String rawSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"100\"><rect width=\"100\" height=\"100\"/></svg>";
        var wmSvg = imgService.generateWatermarkedBuffer(
            rawSvg.getBytes(StandardCharsets.UTF_8), "image/svg+xml", "plan.svg", "ARCHVIZON <script>alert(1)</script>"
        );
        String outSvg = new String(wmSvg.buffer(), StandardCharsets.UTF_8);
        assertFalse(outSvg.contains("<script>"));
        assertTrue(outSvg.contains("&lt;script&gt;"));
        assertTrue(outSvg.contains("id=\"av-wm\""));
    }
}
