package com.alikuxac.humannature.api.consumption;

import java.util.Objects;
import java.util.Optional;

public record ConsumptionPreparation(ConsumptionResult result, Optional<ConsumptionToken> token) {
    public ConsumptionPreparation {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(token, "token");
        if ((result == ConsumptionResult.PREPARED) != token.isPresent()) {
            throw new IllegalArgumentException("Only a prepared consumption has a token");
        }
    }
}
