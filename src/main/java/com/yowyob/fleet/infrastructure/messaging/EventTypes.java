package com.yowyob.fleet.infrastructure.messaging;

/**
 * Catalogue of event types and their current major versions. Keep in sync with docs/events.md.
 */
public final class EventTypes {

    // Produced by FleetMan on application.kafka.topics.operation-events
    public static final String MAINTENANCE_CREATED = "fleet.maintenance.created";
    public static final int MAINTENANCE_CREATED_VERSION = 1;

    public static final String INCIDENT_REPORTED = "fleet.incident.reported";
    public static final int INCIDENT_REPORTED_VERSION = 1;

    // Consumed from the Kernel / central core on application.kafka.topics.kernel-events
    public static final String CORE_ORGANIZATION_SUSPENDED = "core.organization.suspended";
    public static final String CORE_RESOURCE_STATUS_CHANGED = "core.resource.status-changed";
    public static final String CORE_ACTOR_DEACTIVATED = "core.actor.deactivated";
    public static final int CORE_EVENTS_VERSION = 1;

    private EventTypes() {
    }
}
