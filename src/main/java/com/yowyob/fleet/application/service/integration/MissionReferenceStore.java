package com.yowyob.fleet.application.service.integration;

import com.yowyob.fleet.domain.model.ExternalReference;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.Parameter;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Références externes des missions et de leurs arrêts (table fleet.integration_external_references).
 * Point d'accès commun : demandes d'affectation (références à la création de la mission), opération
 * setMissionReferences, lecture des missions et événements de mission.
 */
@Service
@RequiredArgsConstructor
public class MissionReferenceStore {

    private final DatabaseClient db;

    /** Ajoute des références à une mission ({@code stopId} nul) ou à un de ses arrêts. */
    public Mono<Void> add(UUID tripId, UUID stopId, UUID clientUuid, Collection<ExternalReference> refs) {
        if (refs == null || refs.isEmpty()) return Mono.empty();
        return Flux.fromIterable(refs)
                .concatMap(r -> db.sql("""
                                INSERT INTO fleet.integration_external_references
                                    (id, trip_id, stop_id, client_id, system, ref_type, ref_id)
                                VALUES (:id, :trip, :stop, :client, :system, :type, :ref)
                                """)
                        .bind("id", UUID.randomUUID()).bind("trip", tripId)
                        .bind("stop", Parameter.fromOrEmpty(stopId, UUID.class))
                        .bind("client", clientUuid).bind("system", r.system()).bind("type", r.type()).bind("ref", r.id())
                        .then())
                .then();
    }

    /** Remplace les références de niveau mission posées par cette application (les autres sont gardées). */
    public Mono<Void> replaceForMission(UUID tripId, UUID clientUuid, Collection<ExternalReference> refs) {
        return db.sql("DELETE FROM fleet.integration_external_references WHERE trip_id = :trip AND client_id = :client AND stop_id IS NULL")
                .bind("trip", tripId).bind("client", clientUuid).then()
                .then(add(tripId, null, clientUuid, refs));
    }

    /** Références de niveau mission, par mission (toutes applications confondues). */
    public Mono<Map<UUID, List<ExternalReference>>> forMissions(Collection<UUID> tripIds) {
        if (tripIds == null || tripIds.isEmpty()) return Mono.just(Map.of());
        return db.sql("""
                        SELECT trip_id, system, ref_type, ref_id FROM fleet.integration_external_references
                        WHERE trip_id = ANY(:trips) AND stop_id IS NULL ORDER BY created_at, id
                        """)
                .bind("trips", tripIds.toArray(UUID[]::new))
                .map(r -> Map.entry(r.get("trip_id", UUID.class), new ExternalReference(r.get("system", String.class),
                        r.get("ref_type", String.class), r.get("ref_id", String.class))))
                .all()
                .collect(HashMap::new, (Map<UUID, List<ExternalReference>> m, Map.Entry<UUID, ExternalReference> e) ->
                        m.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
    }

    /** Références d'un arrêt. */
    public Flux<ExternalReference> forStop(UUID stopId) {
        return db.sql("SELECT system, ref_type, ref_id FROM fleet.integration_external_references WHERE stop_id = :stop ORDER BY created_at, id")
                .bind("stop", stopId)
                .map(r -> new ExternalReference(r.get("system", String.class), r.get("ref_type", String.class),
                        r.get("ref_id", String.class)))
                .all();
    }
}
