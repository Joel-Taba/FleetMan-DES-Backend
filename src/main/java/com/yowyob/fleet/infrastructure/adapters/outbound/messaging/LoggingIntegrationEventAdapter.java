package com.yowyob.fleet.infrastructure.adapters.outbound.messaging;

import com.yowyob.fleet.domain.ports.out.IntegrationEventPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Implémentation provisoire : journalise les événements d'intégration sans les publier.
 * À remplacer par la publication Kafka (enveloppe versionnée).
 */
@Component
@Slf4j
public class LoggingIntegrationEventAdapter implements IntegrationEventPort {

    @Override
    public Mono<Void> assignmentRequestDecided(AssignmentRequestDecided event) {
        log.info("[integration-event] fleet.assignment-request.decided {}", event);
        return Mono.empty();
    }

    @Override
    public Mono<Void> missionStatusChanged(MissionStatusChanged event) {
        log.info("[integration-event] fleet.mission.status-changed {}", event);
        return Mono.empty();
    }

    @Override
    public Mono<Void> missionStopUpdated(MissionStopUpdated event) {
        log.info("[integration-event] fleet.mission.stop-updated {}", event);
        return Mono.empty();
    }

    @Override
    public Mono<Void> vehicleStatusChanged(VehicleStatusChanged event) {
        log.info("[integration-event] fleet.vehicle.status-changed {}", event);
        return Mono.empty();
    }
}
