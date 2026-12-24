package com.growfin.stockpilot.movement;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

// The body contains business input only. The controller supplies the key and actor separately.
public record MovementRequest(
        @NotNull @Positive @JsonDeserialize(using = WholeNumberDeserializer.class) Long itemId,
        @NotNull MovementType type,
        @NotNull @Positive @JsonDeserialize(using = WholeNumberDeserializer.class) Long quantity,
        AdjustmentDirection direction,
        @Size(max = 500) @JsonDeserialize(using = TextDeserializer.class) String reason,
        @Size(max = 255) @JsonDeserialize(using = TextDeserializer.class) String reference
) {
    // Jackson sees the original JSON token here, before a decimal or a quoted number can be coerced into a Long.
    public static class WholeNumberDeserializer extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Long.class, "Expected a whole JSON number");
            }
            return parser.getLongValue();
        }
    }

    // Keep Jackson's strict token check local to the movement request.
    public static class TextDeserializer extends ValueDeserializer<String> {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return context.reportInputMismatch(String.class, "Expected a JSON string");
            }
            return parser.getString();
        }
    }
}
