package com.yowyob.fleet.domain.model;

import com.yowyob.fleet.domain.exception.TripChecklistException;
import com.yowyob.fleet.domain.model.TripChecklistRules.Answer;
import com.yowyob.fleet.domain.model.TripChecklistRules.State;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TripChecklistRulesTest {

    static List<Answer> allOk() {
        List<Answer> out = new ArrayList<>();
        for (TripChecklistRules.Item item : TripChecklistRules.ITEMS) {
            out.add(new Answer(item.code(), "OK", null, null, null));
        }
        return out;
    }

    static List<Answer> with(String code, Answer answer) {
        List<Answer> out = new ArrayList<>(allOk());
        out.replaceAll(a -> a.itemCode().equals(code) ? answer : a);
        return out;
    }

    private static String codeOf(Runnable r) {
        try {
            r.run();
        } catch (TripChecklistException e) {
            return e.getBusinessCode();
        }
        return null;
    }

    @Test
    @DisplayName("The standard list has the twelve fixed points, only the load can be not applicable")
    void catalog() {
        assertThat(TripChecklistRules.ITEMS).hasSize(12);
        assertThat(TripChecklistRules.ITEMS.stream().filter(TripChecklistRules.Item::notApplicableAllowed).map(TripChecklistRules.Item::code))
                .containsExactly("LOAD_SECURED");
    }

    @Test
    @DisplayName("All OK gives OK; a minor defect gives MINOR_DEFECTS; a major one MAJOR_DEFECTS")
    void results() {
        assertThat(TripChecklistRules.evaluate(allOk()).result()).isEqualTo("OK");
        assertThat(TripChecklistRules.evaluate(with("LOAD_SECURED", new Answer("load_secured", "not_applicable", null, null, null))).result())
                .isEqualTo("OK");
        assertThat(TripChecklistRules.evaluate(with("CABIN_CLEAN", new Answer("CABIN_CLEAN", "DEFECT", "MINOR", "Sièges sales", null))).result())
                .isEqualTo("MINOR_DEFECTS");
        List<Answer> major = with("BRAKES", new Answer("BRAKES", "DEFECT", "MAJOR", "Pédale molle", "/api/v1/files/a.jpg"));
        assertThat(TripChecklistRules.evaluate(major).result()).isEqualTo("MAJOR_DEFECTS");
        assertThat(TripChecklistRules.evaluate(major).answers().get(2).severity()).isEqualTo("MAJOR");
    }

    @Test
    @DisplayName("Every point must be answered once, with known codes and statuses")
    void completeness() {
        assertThat(codeOf(() -> TripChecklistRules.evaluate(List.of()))).isEqualTo("CHK_503");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(allOk().subList(0, 11)))).isEqualTo("CHK_503");
        List<Answer> dup = new ArrayList<>(allOk());
        dup.add(new Answer("TYRES", "OK", null, null, null));
        assertThat(codeOf(() -> TripChecklistRules.evaluate(dup))).isEqualTo("CHK_503");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("TYRES", new Answer("ENGINE", "OK", null, null, null))))).isEqualTo("CHK_503");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("TYRES", new Answer("TYRES", "MAYBE", null, null, null))))).isEqualTo("CHK_503");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("BRAKES", new Answer("BRAKES", "NOT_APPLICABLE", null, null, null))))).isEqualTo("CHK_503");
    }

    @Test
    @DisplayName("A defect needs a severity and a comment, a major one a FleetMan photo")
    void defects() {
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("TYRES", new Answer("TYRES", "DEFECT", null, "Usés", null))))).isEqualTo("CHK_503");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("TYRES", new Answer("TYRES", "DEFECT", "MINOR", " ", null))))).isEqualTo("CHK_504");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("TYRES", new Answer("TYRES", "DEFECT", "MAJOR", "Crevé", null))))).isEqualTo("CHK_505");
        assertThat(codeOf(() -> TripChecklistRules.evaluate(with("TYRES", new Answer("TYRES", "DEFECT", "MAJOR", "Crevé", "http://x/y.jpg"))))).isEqualTo("CHK_503");
    }

    @Test
    @DisplayName("Departure verdict: missing, outdated, waived, OK, minor, major pending, authorized, immobilized")
    void verdicts() {
        UUID v = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertThat(TripChecklistRules.verdict(v, null, null, null, false).state()).isEqualTo(State.MISSING);
        assertThat(TripChecklistRules.verdict(v, other, "OK", null, false).state()).isEqualTo(State.OUTDATED);
        assertThat(TripChecklistRules.verdict(v, null, null, null, true)).isEqualTo(new TripChecklistRules.Verdict(State.WAIVED, true));
        assertThat(TripChecklistRules.verdict(v, v, "OK", null, false).departureAllowed()).isTrue();
        assertThat(TripChecklistRules.verdict(v, v, "MINOR_DEFECTS", null, false).departureAllowed()).isTrue();
        assertThat(TripChecklistRules.verdict(v, v, "MAJOR_DEFECTS", null, true)).isEqualTo(new TripChecklistRules.Verdict(State.MAJOR_PENDING, false));
        assertThat(TripChecklistRules.verdict(v, v, "MAJOR_DEFECTS", "AUTHORIZED", false).departureAllowed()).isTrue();
        assertThat(TripChecklistRules.verdict(v, v, "MAJOR_DEFECTS", "VEHICLE_IMMOBILIZED", false).state()).isEqualTo(State.VEHICLE_IMMOBILIZED);
        assertThat(TripChecklistRules.blockingError(State.OUTDATED).getBusinessCode()).isEqualTo("CHK_506");
        assertThat(TripChecklistRules.blockingError(State.MAJOR_PENDING).getBusinessCode()).isEqualTo("CHK_507");
        assertThat(TripChecklistRules.blockingError(State.VEHICLE_IMMOBILIZED).getBusinessCode()).isEqualTo("CHK_508");
        assertThat(TripChecklistRules.blockingError(State.MINOR_DEFECTS)).isNull();
    }

    @Test
    @DisplayName("Reasons are mandatory")
    void reasons() {
        assertThatThrownBy(() -> TripChecklistRules.requireReason(" a ")).isInstanceOf(TripChecklistException.class);
        assertThat(TripChecklistRules.requireReason("  Pneu changé  ")).isEqualTo("Pneu changé");
    }
}
