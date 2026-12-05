package com.yowyob.fleet.domain.model;

import java.util.Locale;
import java.util.Set;

/**
 * Attelage d'une remorque : une remorque (type TRAILER) ne roule jamais seule, elle est attelée au
 * véhicule tracteur d'un trajet. Seuls un camion ou un tracteur routier peuvent tracter.
 * Le permis E est exigé de qui conduit l'ensemble (catégorie du type TRAILER).
 */
public final class TripCouplingRules {

    public static final String TRAILER_TYPE = "TRAILER";

    /** Types de véhicules qui peuvent tracter une remorque. */
    public static final Set<String> TOWING_TYPES = Set.of("TRUCK", "TRACTOR");

    private TripCouplingRules() {
    }

    public static boolean isTrailer(String vehicleTypeCode) {
        return TRAILER_TYPE.equals(normalize(vehicleTypeCode));
    }

    public static boolean canTow(String vehicleTypeCode) {
        String code = normalize(vehicleTypeCode);
        return code != null && TOWING_TYPES.contains(code);
    }

    private static String normalize(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
