package com.archvizon.web;

import com.archvizon.config.AppProperties;
import com.archvizon.controller.ReviewController;
import com.archvizon.exception.GlobalExceptionHandler;
import com.archvizon.service.interfaces.RealtimeService;
import com.archvizon.service.interfaces.ReviewService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("web")
@ExtendWith(MockitoExtension.class)
class ReviewControllerWebTest {

    @Mock private ReviewService reviewService;
    @Mock private RealtimeService realtimeService;

    @Test
    @DisplayName("ReviewController handles GET portal, JSON revision, and multipart revision")
    void testReviewControllerPortalAndRevisions() throws Exception {
        ReviewController controller = new ReviewController(reviewService, realtimeService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler(new AppProperties()))
            .build();

        when(reviewService.getReviewPortalData("valid-token")).thenReturn(Map.of(
            "project", Map.of("name", "Luxury Apartment"),
            "deliverables", List.of()
        ));

        mockMvc.perform(get("/api/v1/review/valid-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.project.name").value("Luxury Apartment"));

        when(reviewService.submitRevisionViaToken(eq("valid-token"), eq("d1"), any(), isNull()))
            .thenReturn(Map.of("_id", "rev1", "description", "Warm up lighting"));

        mockMvc.perform(post("/api/v1/review/valid-token/deliverables/d1/revisions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"description\":\"Warm up lighting\",\"pin\":{\"x\":12,\"y\":34}}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.revision._id").value("rev1"));

        MockMultipartFile file = new MockMultipartFile("file", "ref.png", "image/png", new byte[]{1, 2, 3});
        when(reviewService.submitRevisionViaToken(eq("valid-token"), eq("d1"), any(), any()))
            .thenReturn(Map.of("_id", "rev2", "attachmentName", "ref.png"));

        mockMvc.perform(multipart("/api/v1/review/valid-token/deliverables/d1/revisions")
                .file(file)
                .param("description", "See attached photo")
                .param("pinX", "45")
                .param("pinY", "55"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.revision.attachmentName").value("ref.png"));
    }
}
