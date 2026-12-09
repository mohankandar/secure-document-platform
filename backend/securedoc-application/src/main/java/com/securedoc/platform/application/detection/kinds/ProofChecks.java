package com.securedoc.platform.application.detection.kinds;

import com.securedoc.platform.application.detection.ownlabel.MrzZone;
import com.securedoc.platform.application.detection.service.ValueShapes;
import com.securedoc.platform.domain.finding.EntityType;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * Task 0317: the proof checks the code holds, by the name the kinds list uses. Each wraps the check today's rules
 * already use ({@link ValueShapes}, {@link MrzZone}), so a kind's proof means the same wherever it is asked; no check
 * is written twice. A name the list uses that is not here refuses startup ({@link KindsListCheck}).
 */
public final class ProofChecks {

    private static final Map<String, ProofCheck> BUILT_IN = index(
            shaped("luhn", EntityType.CREDIT_CARD_NUMBER),
            shaped("aba", EntityType.BANK_ROUTING_NUMBER),
            shaped("ssn-rules", EntityType.SSN),
            shaped("itin-rules", EntityType.ITIN),
            shaped("valid-date", EntityType.DATE_OF_BIRTH),
            shaped("id-shape", EntityType.DRIVERS_LICENSE_NUMBER),
            check("ein-prefix", (text, today) -> result(ValueShapes.ein(text))),
            check("mrz-zone", (text, today) -> text != null && !MrzZone.find(text).isEmpty()
                    ? ProofCheck.Result.PASSED : ProofCheck.Result.NO_PROOF),
            check("label-only", (text, today) -> ProofCheck.Result.NO_PROOF),
            check("none", (text, today) -> ProofCheck.Result.NO_PROOF));

    private ProofChecks() {
    }

    public static Set<String> names() {
        return BUILT_IN.keySet();
    }

    public static Optional<ProofCheck> named(String name) {
        return Optional.ofNullable(BUILT_IN.get(name));
    }

    /** The strongest answer of a kind's proofs, in its list order: a pass wins, then a fail, a mask, not this. */
    public static ProofCheck.Result check(Iterable<String> proofs, String valueText, LocalDate today) {
        ProofCheck.Result best = ProofCheck.Result.NO_PROOF;
        for (String name : proofs) {
            ProofCheck check = named(name).orElseThrow(() -> new IllegalStateException("No proof check " + name));
            ProofCheck.Result r = check.check(valueText, today);
            if (r.ordinal() < best.ordinal()) best = r;
        }
        return best;
    }

    private static ProofCheck shaped(String name, EntityType kind) {
        return check(name, (text, today) -> result(ValueShapes.of(kind, text, today)));
    }

    private static ProofCheck.Result result(ValueShapes.Shape shape) {
        if (shape == null) return ProofCheck.Result.NO_PROOF;
        return switch (shape) {
            case VALID -> ProofCheck.Result.PASSED;
            case DAMAGED -> ProofCheck.Result.FAILED;
            case MASKED -> ProofCheck.Result.MASKED;
            case NONE -> ProofCheck.Result.NOT_THIS;
        };
    }

    private static ProofCheck check(String name, BiFunction<String, LocalDate, ProofCheck.Result> body) {
        return new ProofCheck() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Result check(String valueText, LocalDate today) {
                return body.apply(valueText, today);
            }
        };
    }

    private static Map<String, ProofCheck> index(ProofCheck... checks) {
        Map<String, ProofCheck> map = new LinkedHashMap<>();
        for (ProofCheck c : checks) {
            if (map.put(c.name(), c) != null) throw new IllegalStateException("Proof check " + c.name() + " twice");
        }
        return Collections.unmodifiableMap(map);
    }
}
