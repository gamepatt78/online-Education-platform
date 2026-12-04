package com.learnspace.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnspace.backend.security.AccountPrincipal;
import java.math.BigDecimal;

final class LegacyRecords {

    private LegacyRecords() {
    }

    static BigDecimal number(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (value.isNumber()) {
            return value.decimalValue().stripTrailingZeros();
        }
        if (value.isTextual() && !value.textValue().isBlank()) {
            try {
                return new BigDecimal(value.textValue().strip()).stripTrailingZeros();
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    static boolean belongsTo(JsonNode record, String idField, String emailField, AccountPrincipal account) {
        JsonNode email = record.path(emailField);
        if (email.isTextual() && !email.textValue().isBlank()) {
            return email.textValue().strip().equalsIgnoreCase(account.email());
        }
        BigDecimal id = number(record.path(idField));
        return id != null && id.compareTo(BigDecimal.valueOf(account.id())) == 0;
    }
}
