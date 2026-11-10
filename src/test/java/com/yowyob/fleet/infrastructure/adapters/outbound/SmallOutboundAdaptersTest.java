package com.yowyob.fleet.infrastructure.adapters.outbound;

import com.yowyob.fleet.domain.model.AlertEvent;
import com.yowyob.fleet.domain.model.AlertRule;
import com.yowyob.fleet.domain.model.GeofencePoint;
import com.yowyob.fleet.domain.ports.out.AlertEventPersistencePort;
import com.yowyob.fleet.domain.ports.out.ExternalNotificationPort;
import com.yowyob.fleet.domain.ports.out.OperationEventPort;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.FakeDistanceAdapter;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.FakePasswordResetStore;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.FakePaymentAdapter;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.KernelNotificationAdapter;
import com.yowyob.fleet.infrastructure.adapters.outbound.external.client.KernelNotificationApiClient;
import com.yowyob.fleet.infrastructure.adapters.outbound.messaging.KafkaOperationEventAdapter;
import com.yowyob.fleet.infrastructure.adapters.outbound.notification.InAppAlertAdapter;
import com.yowyob.fleet.infrastructure.config.KernelTokenHolder;
import com.yowyob.fleet.infrastructure.support.PassThroughCircuitBreaker;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.reactive.ReactiveKafkaProducerTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;
import reactor.kafka.sender.SenderResult;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmallOutboundAdaptersTest {

    @Test
    void fakeDistance_usesHaversine() {
        FakeDistanceAdapter d = new FakeDistanceAdapter();
        assertEquals(0.0, d.calculateTotalDistanceKm(null));
        assertEquals(0.0, d.calculateTotalDistanceKm(List.of(new GeofencePoint(null, 3.8, 11.5, 0))));
        // One degree of latitude is about 111.19 km.
        assertEquals(111.19, d.calculateTotalDistanceKm(List.of(new GeofencePoint(null, 0.0, 0.0, 0),
                new GeofencePoint(null, 1.0, 0.0, 1))));
    }

    @Test
    void passwordResetStore_tokensAreSingleUseAndNormalized() {
        FakePasswordResetStore store = new FakePasswordResetStore();
        String token = store.issueToken("  Ann@X.CM ");
        assertEquals("ann@x.cm", store.consumeToken(token).orElseThrow());
        assertTrue(store.consumeToken(token).isEmpty());
        assertTrue(store.consumeToken(" ").isEmpty());
        assertTrue(store.consumeToken(null).isEmpty());
    }

    @Test
    void fakePayment_returnsStableWalletAndRandomTransactions() {
        FakePaymentAdapter p = new FakePaymentAdapter();
        UUID owner = UUID.randomUUID();
        StepVerifier.create(p.getBalance(owner, null)).expectNext(new BigDecimal("500000.00")).verifyComplete();
        assertEquals(p.initializeWallet(owner, "Ann", null).block().id(), p.initializeWallet(owner, "Ann", null).block().id());
        StepVerifier.create(p.debitWallet(owner, BigDecimal.ONE, null)).expectNextCount(1).verifyComplete();
        StepVerifier.create(p.creditWallet(owner, BigDecimal.ONE, null)).expectNextCount(1).verifyComplete();
    }

    @Test
    void kernelNotification_sendsEmailDeliveryAndDegradesOnFailure() {
        KernelNotificationApiClient client = mock(KernelNotificationApiClient.class);
        KernelTokenHolder tokens = mock(KernelTokenHolder.class);
        when(tokens.getValidAccessToken()).thenReturn(Mono.just("sys"));
        when(client.sendDelivery(anyString(), anyString(), anyString(), any())).thenReturn(Mono.empty());
        KernelNotificationAdapter n = new KernelNotificationAdapter(client, tokens, PassThroughCircuitBreaker.kernelCallSupport(), "t1", "o1");
        StepVerifier.create(n.sendEmail("ann@x.cm", "Hello", "Body")).verifyComplete();
        verify(client).sendDelivery("Bearer sys", "t1", "o1",
                new KernelNotificationApiClient.SendDeliveryRequest("ann@x.cm", "EMAIL", "Hello", "Body"));
        when(client.sendDelivery(anyString(), anyString(), anyString(), any())).thenReturn(Mono.error(new IllegalStateException()));
        StepVerifier.create(n.sendEmail("ann@x.cm", "Hello", "Body")).verifyComplete();
    }

    @Test
    void inAppAlerts_saveEventAndEmailOnlyWithRecipient() {
        AlertEventPersistencePort events = mock(AlertEventPersistencePort.class);
        ExternalNotificationPort mail = mock(ExternalNotificationPort.class);
        InAppAlertAdapter a = new InAppAlertAdapter(events, mail);
        AlertEvent e = new AlertEvent(null, null, "Rule", UUID.randomUUID(), AlertRule.TriggerType.BUDGET_THRESHOLD,
                AlertRule.ActionType.EMAIL, "Budget", "80%", null, null, null, null, null);
        when(events.save(e)).thenReturn(Mono.just(e));
        when(mail.sendEmail(anyString(), anyString(), anyString())).thenReturn(Mono.error(new IllegalStateException("smtp")));
        StepVerifier.create(a.sendInApp(e)).expectNext(e).verifyComplete();
        StepVerifier.create(a.sendEmail(e, " ")).verifyComplete();
        StepVerifier.create(a.sendEmail(e, null)).verifyComplete();
        verify(mail, never()).sendEmail(any(), any(), any());
        StepVerifier.create(a.sendEmail(e, "boss@x.cm")).verifyComplete();
        verify(mail).sendEmail("boss@x.cm", "Budget", "80%");
    }

    @Test
    @SuppressWarnings("unchecked")
    void kafkaOperationEvents_areKeyedByEntityId() {
        ReactiveKafkaProducerTemplate<String, Object> producer = mock(ReactiveKafkaProducerTemplate.class);
        SenderResult<Void> result = mock(SenderResult.class);
        when(result.recordMetadata()).thenReturn(new RecordMetadata(new TopicPartition("ops", 0), 0, 0, 0, 0, 0));
        when(producer.send(eq("ops"), anyString(), any())).thenReturn(Mono.just(result));
        KafkaOperationEventAdapter k = new KafkaOperationEventAdapter(producer);
        ReflectionTestUtils.setField(k, "operationEventsTopic", "ops");
        UUID maintenance = UUID.randomUUID();
        UUID incident = UUID.randomUUID();
        var m = new OperationEventPort.MaintenanceCreatedEvent(maintenance, "Brakes", UUID.randomUUID(), "LT-1", null, UUID.randomUUID());
        var i = new OperationEventPort.IncidentReportedEvent(incident, "ACCIDENT", "HIGH", UUID.randomUUID(), "LT-1", null, null, true);
        StepVerifier.create(k.publishMaintenanceCreated(m)).verifyComplete();
        StepVerifier.create(k.publishIncidentReported(i)).verifyComplete();
        verify(producer).send("ops", maintenance.toString(), m);
        verify(producer).send("ops", incident.toString(), i);
    }
}
