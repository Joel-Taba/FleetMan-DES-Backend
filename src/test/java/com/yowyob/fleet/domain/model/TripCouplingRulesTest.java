package com.yowyob.fleet.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TripCouplingRulesTest {

    @Test
    @DisplayName("Only trucks and road tractors tow; a trailer is recognised whatever the case")
    void towing() {
        assertThat(TripCouplingRules.canTow("TRUCK")).isTrue();
        assertThat(TripCouplingRules.canTow("tractor")).isTrue();
        assertThat(TripCouplingRules.canTow("CAR")).isFalse();
        assertThat(TripCouplingRules.canTow("BUS")).isFalse();
        assertThat(TripCouplingRules.canTow(null)).isFalse();
        assertThat(TripCouplingRules.isTrailer(" trailer ")).isTrue();
        assertThat(TripCouplingRules.isTrailer("TRUCK")).isFalse();
    }

    @Test
    @DisplayName("Towing with a trailer needs licence category E")
    void licence() {
        assertThat(DrivingLicenseRules.defaultCategoryFor("TRAILER")).isEqualTo("E");
        assertThat(DrivingLicenseRules.covers("C, E", "E")).isTrue();
        assertThat(DrivingLicenseRules.covers("B,C", "E")).isFalse();
    }
}
