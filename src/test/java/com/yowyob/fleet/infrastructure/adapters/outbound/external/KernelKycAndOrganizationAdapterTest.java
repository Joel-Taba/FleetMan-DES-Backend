package com.yowyob.fleet.infrastructure.adapters.outbound.external;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yowyob.fleet.domain.ports.out.ExternalOrganizationPort;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.client.KernelAuthApiClient.ApiResponse;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.client.KernelOrganizationApiClient;
import com.yowyob.fleet.infrastructure.adapters.outbound.kernel.exception.KernelException;
import com.yowyob.fleet.infrastructure.config.KernelTokenHolder;
import com.yowyob.fleet.infrastructure.support.PassThroughCircuitBreaker;
import com.yowyob.fleet.infrastructure.support.StubExchange;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KernelKycAndOrganizationAdapterTest {

    // ── KYC ───────────────────────────────────────────────────────────────

    private final KernelTokenHolder tokens = mock(KernelTokenHolder.class);

    private KernelKycAdapter kyc(StubExchange http) {
        return new KernelKycAdapter(http.webClient(), tokens, PassThroughCircuitBreaker.kernelCallSupport(),
                new ObjectMapper(), "tenant-1");
    }

    @Test
    void kycVerify_mapsWrappedAnalysis() {
        StubExchange http = new StubExchange().on("POST /api/kyc/verify", HttpStatus.OK, """
                {"data":{"documentType":"PERMIT","documentNumber":"B-123","holderName":" ","isValid":true,
                 "confidenceScore":0.93,"hasUncertainty":false,"additionalFields":{"category":"B","points":12},
                 "expirationDate":null}}
                """);
        StepVerifier.create(kyc(http).verify(new byte[]{1}, "permit.jpg", "image/jpeg", "user"))
                .assertNext(a -> {
                    assertEquals("PERMIT", a.documentType());
                    assertEquals("B-123", a.documentNumber());
                    assertNull(a.holderName());
                    assertNull(a.expirationDate());
                    assertTrue(a.isValid());
                    assertEquals(0.93, a.confidenceScore());
                    assertFalse(a.hasUncertainty());
                    assertEquals(Map.of("category", "B", "points", "12"), a.additionalFields());
                })
                .verifyComplete();
        assertEquals("Bearer user", http.last().headers().getFirst("Authorization"));
        assertEquals("tenant-1", http.last().headers().getFirst("X-Tenant-Id"));
    }

    @Test
    void kycVerify_flatPayloadAndSystemToken() {
        when(tokens.getValidAccessToken()).thenReturn(Mono.just("Bearer system"));
        StubExchange http = new StubExchange().on("POST /api/kyc/verify", HttpStatus.OK, "{\"isValid\":false,\"validationMessage\":\"blurry\"}");
        StepVerifier.create(kyc(http).verify(new byte[]{1}, null, null, null))
                .assertNext(a -> {
                    assertFalse(a.isValid());
                    assertEquals("blurry", a.validationMessage());
                    assertNull(a.confidenceScore());
                    assertEquals(Map.of(), a.additionalFields());
                })
                .verifyComplete();
        assertEquals("Bearer system", http.last().headers().getFirst("Authorization"));
    }

    @Test
    void kycFailures_degradeToKycUnavailable() {
        StubExchange broken = new StubExchange().on("POST /api/kyc/verify", HttpStatus.OK, "not-json");
        StepVerifier.create(kyc(broken).verify(new byte[]{1}, "a.pdf", "application/pdf", "t"))
                .expectErrorSatisfies(e -> assertEquals("KYC_UNAVAILABLE", ((KernelException) e).getKernelCode())).verify();
        StubExchange down = new StubExchange().on("POST /api/kyc/verify", HttpStatus.BAD_GATEWAY, "{}");
        StepVerifier.create(kyc(down).verify(new byte[]{1}, "a.pdf", "application/pdf", "t"))
                .expectError(KernelException.class).verify();
    }

    // ── Organizations ─────────────────────────────────────────────────────

    private final KernelOrganizationApiClient orgs = mock(KernelOrganizationApiClient.class);
    private final KernelOrganizationAdapter orgAdapter =
            new KernelOrganizationAdapter(orgs, PassThroughCircuitBreaker.kernelCallSupport(), "tenant-1");
    private final UUID orgId = UUID.randomUUID();

    private static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, "ok", null, null);
    }

    private static <T> ApiResponse<T> ko(String message) {
        return new ApiResponse<>(false, null, message, null, null);
    }

    private KernelOrganizationApiClient.OrganizationResponse org(String display) {
        return new KernelOrganizationApiClient.OrganizationResponse(orgId, null, null, "APPROVED", "ACME", display,
                "Acme SARL", "ACTIVE", true);
    }

    @Test
    void getAndCreateOrganization_mapDisplayNameWithLegalFallback() {
        when(orgs.getOrganization("Bearer t", "tenant-1", orgId.toString(), orgId)).thenReturn(Mono.just(ok(org(null))));
        StepVerifier.create(orgAdapter.getOrganization(orgId, "t"))
                .assertNext(o -> {
                    assertEquals("Acme SARL", o.displayName());
                    assertTrue(o.active());
                })
                .verifyComplete();

        when(orgs.createOrganization(eq("Bearer t"), eq("tenant-1"), any())).thenReturn(Mono.just(ok(org("Acme"))));
        StepVerifier.create(orgAdapter.createOrganization(new ExternalOrganizationPort.CreateOrganizationCommand(
                        UUID.randomUUID(), "ACME", "Acme", "Acme SARL", "FLEET_MANAGEMENT"), "Bearer t"))
                .assertNext(o -> assertEquals("Acme", o.displayName())).verifyComplete();
        assertTrue(orgAdapter.isEnabled());
    }

    @Test
    void invalidOrganizationResponses_degradeToEmpty() {
        when(orgs.getOrganization(anyString(), anyString(), anyString(), any())).thenReturn(Mono.just(ko("nope")));
        StepVerifier.create(orgAdapter.getOrganization(orgId, "t")).verifyComplete();
    }

    @Test
    void approveOrganization_failsOnKernelRefusal() {
        when(orgs.approveOrganization(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.just(ok(null)));
        StepVerifier.create(orgAdapter.approveOrganization(orgId, "kyc ok", "t")).verifyComplete();
        when(orgs.approveOrganization(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.just(ko("denied")));
        StepVerifier.create(orgAdapter.approveOrganization(orgId, "kyc ok", "t")).expectError(IllegalStateException.class).verify();
    }

    @Test
    void subscribeService_isIdempotentForAlreadySubscribedOrConflict() {
        when(orgs.subscribeService(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.just(ok(null)));
        StepVerifier.create(orgAdapter.subscribeService(orgId, "FLEET_MANAGEMENT", "t")).verifyComplete();
        when(orgs.subscribeService(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.just(ko("Service ALREADY subscribed")));
        StepVerifier.create(orgAdapter.subscribeService(orgId, "FLEET_MANAGEMENT", "t")).verifyComplete();
        when(orgs.subscribeService(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.just(ko(null)));
        StepVerifier.create(orgAdapter.subscribeService(orgId, "FLEET_MANAGEMENT", "t")).expectError(IllegalStateException.class).verify();
        when(orgs.subscribeService(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.error(
                WebClientResponseException.create(409, "Conflict", new HttpHeaders(), new byte[0], null)));
        StepVerifier.create(orgAdapter.subscribeService(orgId, "FLEET_MANAGEMENT", "t")).verifyComplete();
        when(orgs.subscribeService(anyString(), anyString(), eq(orgId), any())).thenReturn(Mono.error(
                WebClientResponseException.create(500, "x", new HttpHeaders(), new byte[0], null)));
        StepVerifier.create(orgAdapter.subscribeService(orgId, "FLEET_MANAGEMENT", "t"))
                .expectError(WebClientResponseException.class).verify();
        verify(orgs, org.mockito.Mockito.times(5)).subscribeService(eq("Bearer t"), eq("tenant-1"), eq(orgId), any());
    }
}
