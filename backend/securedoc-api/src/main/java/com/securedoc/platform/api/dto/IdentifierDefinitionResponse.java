package com.securedoc.platform.api.dto;

import com.documentplatform.fields.FieldDefinition;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record IdentifierDefinitionResponse(
        String key,
        String label,
        boolean required,
        boolean primary,
        boolean searchable,
        boolean extractable,
        boolean displayable,
        int displayOrder,
        @JsonUnwrapped CaseFieldRules rules,
        /* Task 0268: must have a value before export; New case shows such a field as optional, "needed before export". */
        boolean requiredAtExport
) {
    public static IdentifierDefinitionResponse of(FieldDefinition d, boolean extractable) {
        return of(d, extractable, d.spec().required());
    }

    public static IdentifierDefinitionResponse of(FieldDefinition d, boolean extractable, boolean requiredAtExport) {
        var spec = d.spec();
        return new IdentifierDefinitionResponse(d.key().value(), spec.label(), spec.required(), spec.primary(),
                spec.searchable(), extractable, spec.displayable(), spec.displayOrder(), CaseFieldRules.of(spec),
                requiredAtExport);
    }
}
