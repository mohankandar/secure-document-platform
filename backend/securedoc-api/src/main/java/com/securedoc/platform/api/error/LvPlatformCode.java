package com.securedoc.platform.api.error;

import com.documentplatform.errors.PlatformCode;
import com.securedoc.platform.domain.error.LvErrorCode;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Task 0057: a LexaVault code (LV-...) in the shared error shape (platform-errors, docs/design/error-codes.md section 3,
 * "map to it"). Names and texts are LexaVault's own; nothing is renamed.
 */
public record LvPlatformCode(LvErrorCode lv, String technical) implements PlatformCode {

    /**
     * Task 0150: {@code technical} is what the failure really was, safe to log (for example
     * {@code type=JpaSystemException sqlState=22001 table=findings correlation=…}, built by
     * {@code ProcessingIncidentService.technicalDetail}); it follows the cause on the failure line. Never a message or
     * a value. Null for none.
     */
    public LvPlatformCode {
        Objects.requireNonNull(lv, "lv");
        if (technical != null && technical.isBlank()) technical = null;
    }

    public LvPlatformCode(LvErrorCode lv) {
        this(lv, null);
    }

    @Override
    public String name() {
        return lv.name();
    }

    @Override
    public String code() {
        return lv.code();
    }

    @Override
    public Kind kind() {
        return switch (lv.kind()) {
            case REFUSED, NOT_ALLOWED -> Kind.REFUSED;
            case WARNING, WAITING -> Kind.INFO;
            case STOPPED, EXPORT_FAILED, SET_UP, SYSTEM -> Kind.FAILED;
        };
    }

    @Override
    public String userMessage() {
        return lv.title();
    }

    @Override
    public String cause() {
        return technical == null ? lv.description() : lv.description() + " (" + technical + ")";
    }

    @Override
    public String fix() {
        return lv.whatToDo();
    }

    @Override
    public String supportNote() {
        return "Who acts: " + lv.whoActs() + ".";
    }

    @Override
    public OptionalInt httpStatus() {
        return lv.httpStatus().map(OptionalInt::of).orElseGet(OptionalInt::empty);
    }

    @Override
    public String family() {
        return "LvErrorCode";
    }
}
