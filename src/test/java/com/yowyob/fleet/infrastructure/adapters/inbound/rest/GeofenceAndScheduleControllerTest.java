package com.yowyob.fleet.infrastructure.adapters.inbound.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yowyob.fleet.application.service.AccessScopeService;
import com.yowyob.fleet.application.service.GeofenceService;
import com.yowyob.fleet.application.service.ResourceAccessService;
import com.yowyob.fleet.application.service.WorkRulesService;
import com.yowyob.fleet.domain.model.GeofenceZone;
import com.yowyob.fleet.domain.model.Schedule;
import com.yowyob.fleet.domain.ports.in.ManageScheduleUseCase;
import com.yowyob.fleet.infrastructure.support.ControllerClient;
import com.yowyob.fleet.infrastructure.support.TestAuth;
import com.yowyob.fleet.infrastructure.support.Tracked;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeofenceAndScheduleControllerTest {

    private final UUID me = UUID.randomUUID();

    // ── Geofence ──────────────────────────────────────────────────────────

    private final GeofenceService geofences = mock(GeofenceService.class);
    private final WebTestClient geo = ControllerClient.bind(new GeofenceController(geofences, new ObjectMapper()), TestAuth.manager(me));

    @Test
    void createPolygonZone_convertsLngLatPairsToVertices() {
        when(geofences.createZone(any())).thenReturn(Mono.empty());
        String body = """
                {"fleetManagerId":"%s","type":"POLYGON","title":"Depot","isTemporalEnabled":true,"startTime":"08:00:00",
                 "polygon":{"type":"Polygon","coordinates":[[[11.5,3.8],[11.6,3.8],[11.6,3.9]]]}}
                """.formatted(me);
        geo.post().uri("/api/v1/geofence/zones").contentType(MediaType.APPLICATION_JSON).bodyValue(body)
                .exchange().expectStatus().isCreated();
        ArgumentCaptor<GeofenceZone> c = ArgumentCaptor.forClass(GeofenceZone.class);
        verify(geofences).createZone(c.capture());
        GeofenceZone z = c.getValue();
        assertEquals(me, z.managerId());
        assertEquals(3, z.vertices().size());
        assertEquals(3.8, z.vertices().get(0).latitude());
        assertEquals(11.5, z.vertices().get(0).longitude());
        assertEquals(LocalTime.of(8, 0), z.startTime());
        assertNull(z.centerLatitude());
    }

    @Test
    void createCircleZone_readsCenterAndRadius_andRequiresTitle() {
        when(geofences.createZone(any())).thenReturn(Mono.empty());
        String body = """
                {"fleetManagerId":"%s","type":"CIRCLE","title":"Office","center":{"coordinates":[11.5,3.8]},"radius":250}
                """.formatted(me);
        geo.post().uri("/api/v1/geofence/zones").contentType(MediaType.APPLICATION_JSON).bodyValue(body)
                .exchange().expectStatus().isCreated();
        ArgumentCaptor<GeofenceZone> c = ArgumentCaptor.forClass(GeofenceZone.class);
        verify(geofences).createZone(c.capture());
        assertEquals(3.8, c.getValue().centerLatitude());
        assertEquals(250.0, c.getValue().radius());
        assertEquals(0, c.getValue().vertices().size());

        geo.post().uri("/api/v1/geofence/zones").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"type\":\"CIRCLE\"}").exchange().expectStatus().isBadRequest();
    }

    @Test
    void zoneQueriesAndMutations_delegateWithCaller() {
        UUID fleet = UUID.randomUUID();
        UUID zone = UUID.randomUUID();
        when(geofences.getMyExternalZones(eq(me), any())).thenReturn(Flux.just(Map.of("id", "z")));
        when(geofences.getZonesByFleet(me, fleet)).thenReturn(Flux.empty());
        when(geofences.getExternalZoneDetails(any(), eq(zone))).thenReturn(Mono.just(Map.of("id", zone.toString())));
        when(geofences.getExternalAlerts(1, 5)).thenReturn(Mono.just(Map.of("content", java.util.List.of())));
        when(geofences.updateRemoteZone(eq("c"), eq(zone), anyMap(), eq(me))).thenReturn(Mono.empty());
        when(geofences.assignZoneToFleet(zone, fleet, me)).thenReturn(Mono.empty());
        when(geofences.deleteZone(zone, "p", me)).thenReturn(Mono.empty());

        for (String path : new String[]{"/circles", "/polygons", "/my-zones", ""}) {
            geo.get().uri("/api/v1/geofence" + path).exchange().expectStatus().isOk();
        }
        verify(geofences).getMyExternalZones(me, "CIRCLE");
        verify(geofences).getMyExternalZones(me, "POLYGON");
        geo.get().uri("/api/v1/geofence/fleet/{f}", fleet).exchange().expectStatus().isOk();
        geo.get().uri("/api/v1/geofence/c/{id}", zone).exchange().expectStatus().isOk();
        geo.get().uri("/api/v1/geofence/zones/{id}", zone).exchange().expectStatus().isOk();
        geo.get().uri("/api/v1/geofence/alerts?page=1&size=5").exchange().expectStatus().isOk();
        geo.get().uri("/api/v1/geofence/alerts/all?page=1&size=5").exchange().expectStatus().isOk();
        geo.put().uri("/api/v1/geofence/c/{id}", zone).contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"title\":\"Renamed\"}").exchange().expectStatus().isOk();
        geo.patch().uri("/api/v1/geofence/{id}/assign-fleet/{f}", zone, fleet).exchange().expectStatus().isOk();
        geo.delete().uri("/api/v1/geofence/p/{id}", zone).exchange().expectStatus().isOk();
        verify(geofences).assignZoneToFleet(zone, fleet, me);
        verify(geofences).deleteZone(zone, "p", me);
    }

    // ── Schedules ─────────────────────────────────────────────────────────

    private final ManageScheduleUseCase schedules = mock(ManageScheduleUseCase.class);
    private final AccessScopeService scope = mock(AccessScopeService.class);
    private final ResourceAccessService access = mock(ResourceAccessService.class);
    private final WorkRulesService workRules = mock(WorkRulesService.class);
    private final WebTestClient sched = ControllerClient.bind(new ScheduleController(schedules, scope, access, workRules), TestAuth.manager(me));
    private final UUID fleetId = UUID.randomUUID();

    private Schedule schedule(UUID id) {
        return new Schedule(id, fleetId, me, "Week 46", Schedule.PeriodType.WEEKLY, LocalDate.of(2026, 11, 9),
                LocalDate.of(2026, 11, 15), null, null, null, me);
    }

    private String body() {
        return "{\"fleetId\":\"" + fleetId + "\",\"title\":\"Week 46\",\"periodType\":\"WEEKLY\","
                + "\"startDate\":\"2026-11-09\",\"endDate\":\"2026-11-15\"}";
    }

    @Test
    void createSchedule_requiresFleetAccess() {
        UUID id = UUID.randomUUID();
        Tracked<Schedule> created = Tracked.of(schedule(id));
        when(schedules.createSchedule(any())).thenReturn(created.mono());
        when(workRules.ackSummary(any())).thenReturn(Mono.just(new WorkRulesService.AckSummary(4, 3, 1)));
        when(scope.assertFleetAccess(me, fleetId)).thenReturn(Mono.error(new AccessDeniedException("no")));
        sched.post().uri("/api/v1/schedules").contentType(MediaType.APPLICATION_JSON).bodyValue(body()).exchange().expectStatus().isForbidden();
        assertFalse(created.wasSubscribed());

        when(scope.assertFleetAccess(me, fleetId)).thenReturn(Mono.empty());
        sched.post().uri("/api/v1/schedules").contentType(MediaType.APPLICATION_JSON).bodyValue(body()).exchange().expectStatus().isCreated()
                .expectBody().jsonPath("$.id").isEqualTo(id.toString());
        sched.post().uri("/api/v1/schedules").contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange().expectStatus().isBadRequest();
    }

    @Test
    void scheduleLifecycleAndListings() {
        UUID id = UUID.randomUUID();
        Schedule s = schedule(id);
        when(workRules.ackSummary(id)).thenReturn(Mono.just(new WorkRulesService.AckSummary(0, 0, 0)));
        when(access.assertScheduleAccess(me, id)).thenReturn(Mono.empty());
        when(scope.assertFleetAccess(me, fleetId)).thenReturn(Mono.empty());
        when(schedules.getById(id)).thenReturn(Mono.just(s));
        when(schedules.getAllByManager(me)).thenReturn(Flux.just(s));
        when(schedules.getAllByFleet(fleetId)).thenReturn(Flux.just(s));
        when(schedules.getByPeriod(me, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))).thenReturn(Flux.just(s));
        when(schedules.publish(id)).thenReturn(Mono.just(s));
        when(schedules.archive(id)).thenReturn(Mono.just(s));
        when(schedules.update(any())).thenReturn(Mono.just(s));
        when(schedules.delete(id)).thenReturn(Mono.empty());

        sched.get().uri("/api/v1/schedules").exchange().expectStatus().isOk().expectBody().jsonPath("$.content.length()").isEqualTo(1);
        sched.get().uri("/api/v1/schedules/{id}", id).exchange().expectStatus().isOk();
        sched.get().uri("/api/v1/schedules/fleet/{f}", fleetId).exchange().expectStatus().isOk();
        sched.get().uri("/api/v1/schedules/range?start=2026-11-01&end=2026-11-30").exchange().expectStatus().isOk();
        sched.put().uri("/api/v1/schedules/{id}/publish", id).exchange().expectStatus().isOk();
        sched.patch().uri("/api/v1/schedules/{id}/publish", id).exchange().expectStatus().isOk();
        sched.put().uri("/api/v1/schedules/{id}/archive", id).exchange().expectStatus().isOk();
        sched.patch().uri("/api/v1/schedules/{id}/archive", id).exchange().expectStatus().isOk();
        sched.patch().uri("/api/v1/schedules/{id}", id).contentType(MediaType.APPLICATION_JSON).bodyValue(body()).exchange().expectStatus().isOk();
        sched.delete().uri("/api/v1/schedules/{id}", id).exchange().expectStatus().isNoContent();
        ArgumentCaptor<ManageScheduleUseCase.UpdateScheduleCommand> u = ArgumentCaptor.forClass(ManageScheduleUseCase.UpdateScheduleCommand.class);
        verify(schedules).update(u.capture());
        assertEquals("Week 46", u.getValue().title());
    }
}
