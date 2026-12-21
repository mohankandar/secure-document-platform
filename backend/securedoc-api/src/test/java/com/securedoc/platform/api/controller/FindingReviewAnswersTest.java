package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.exception.GlobalExceptionHandler;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.in.ConfirmFindingUseCase;
import com.securedoc.platform.application.port.in.DismissFindingUseCase;
import com.securedoc.platform.application.port.in.UpdateFindingBoundingBoxUseCase;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A finding decision for an id the entity does not know, or without the review task it belongs to, is the caller's
 * mistake: 404 or 400 with the same answer for every such id, never a 500.
 */
class FindingReviewAnswersTest {

    private static final String BOX = "\"left\":0.1,\"top\":0.1,\"width\":0.2,\"height\":0.2";

    private final ConfirmFindingUseCase confirm = mock(ConfirmFindingUseCase.class);
    private final DismissFindingUseCase dismiss = mock(DismissFindingUseCase.class);
    private final UpdateFindingBoundingBoxUseCase box = mock(UpdateFindingBoundingBoxUseCase.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        RequestContextResolver context = mock(RequestContextResolver.class);
        when(context.resolvePrincipal(any())).thenReturn(AuthenticatedPrincipal.of(ActorId.generate(),
                TenantId.of(UUID.randomUUID()), "reviewer", Set.of("DOCUMENT_PROCESSOR")));
        when(context.resolveCorrelationId(any())).thenReturn(CorrelationId.generate());
        mvc = MockMvcBuilders.standaloneSetup(new FindingReviewController(confirm, dismiss, box, context))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void anUnknownFindingWithoutAReviewTaskIsRefusedAs400OnEveryRoute() throws Exception {
        for (String route : List.of("confirm", "dismiss", "bounding-box")) {
            String body = route.equals("bounding-box") ? "{" + BOX + "}" : "{\"reason\":\"checked\"}";
            mvc.perform(post("/api/v1/findings/" + UUID.randomUUID() + "/" + route)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("LV-CFG-001"));
        }
        verifyNoInteractions(confirm, dismiss, box);
    }

    @Test
    void aBoundingBoxWithoutItsNumbersIsRefusedAs400() throws Exception {
        mvc.perform(post("/api/v1/findings/" + UUID.randomUUID() + "/bounding-box")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewTaskId\":\"" + UUID.randomUUID() + "\",\"left\":0.1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("LV-CFG-001"));
        verifyNoInteractions(box);
    }

    @Test
    void anUnknownFindingWithAReviewTaskIs404OnEveryRoute() throws Exception {
        NotFoundException unknown = new NotFoundException("Finding", "unknown");
        doThrow(unknown).when(confirm).execute(any());
        doThrow(unknown).when(dismiss).execute(any());
        doThrow(unknown).when(box).execute(any());
        for (String route : List.of("confirm", "dismiss", "bounding-box")) {
            String task = "\"reviewTaskId\":\"" + UUID.randomUUID() + "\"";
            String body = route.equals("bounding-box") ? "{" + task + "," + BOX + "}" : "{" + task + "}";
            mvc.perform(post("/api/v1/findings/" + UUID.randomUUID() + "/" + route)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isNotFound());
        }
    }
}
