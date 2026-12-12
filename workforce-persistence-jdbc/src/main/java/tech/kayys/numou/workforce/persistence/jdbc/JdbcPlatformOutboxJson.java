package tech.kayys.numou.workforce.persistence.jdbc;

import tech.kayys.numou.foundation.domain.event.DomainEvent;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.time.temporal.TemporalAccessor;
import java.util.UUID;

/**
 * Serializes Workforce domain events in the platform outbox envelope v1 format.
 * The payload uses the shared JsonDomainEvent shape so the platform relay can
 * deserialize it through its configured generic-event fallback.
 */
final class JdbcPlatformOutboxJson {
    private JdbcPlatformOutboxJson() { }

    static String serialize(DomainEvent event) {
        String eventId = event.eventId().toString();
        String occurredAt = event.occurredAt().toString();
        StringBuilder json = new StringBuilder(512);
        json.append('{')
                .append("\"specVersion\":\"1\",")
                .append("\"eventId\":").append(quote(eventId)).append(',')
                .append("\"eventType\":").append(quote(event.eventType())).append(',')
                .append("\"eventVersion\":\"1.0\",")
                .append("\"correlationId\":null,")
                .append("\"causationId\":null,")
                .append("\"tenantId\":null,")
                .append("\"participantId\":null,")
                .append("\"actorId\":null,")
                .append("\"occurredAt\":").append(quote(occurredAt)).append(',')
                .append("\"traceId\":null,")
                .append("\"payload\":{")
                .append("\"eventId\":").append(quote(eventId)).append(',')
                .append("\"occurredAtIso\":").append(quote(occurredAt)).append(',')
                .append("\"eventType\":").append(quote(event.eventType())).append(',')
                .append("\"data\":");
        appendRecordData(json, event);
        return json.append("}}").toString();
    }

    private static void appendRecordData(StringBuilder json, Object value) {
        if (!value.getClass().isRecord()) {
            throw new IllegalArgumentException("Outbox event must be a record: " + value.getClass().getName());
        }
        json.append('{');
        boolean first = true;
        for (RecordComponent component : value.getClass().getRecordComponents()) {
            String name = component.getName();
            if ("eventId".equals(name) || "occurredAt".equals(name)) continue;
            if (!first) json.append(',');
            first = false;
            json.append(quote(name)).append(':');
            try {
                appendValue(json, component.getAccessor().invoke(value));
            } catch (IllegalAccessException | InvocationTargetException failure) {
                throw new IllegalArgumentException("Cannot serialize outbox event field " + name, failure);
            }
        }
        json.append('}');
    }

    private static void appendValue(StringBuilder json, Object value) {
        if (value == null) { json.append("null"); return; }
        if (value instanceof String || value instanceof Character
                || value instanceof UUID || value instanceof TemporalAccessor || value instanceof Enum<?>) {
            String text = value instanceof Enum<?> e ? e.name()
                    : value instanceof UUID || value instanceof TemporalAccessor ? value.toString() : String.valueOf(value);
            json.append(quote(text));
            return;
        }
        if (value instanceof Number || value instanceof Boolean) { json.append(value); return; }
        if (value.getClass().isRecord()) {
            json.append('{');
            boolean first = true;
            for (RecordComponent component : value.getClass().getRecordComponents()) {
                if (!first) json.append(',');
                first = false;
                json.append(quote(component.getName())).append(':');
                try {
                    appendValue(json, component.getAccessor().invoke(value));
                } catch (IllegalAccessException | InvocationTargetException failure) {
                    throw new IllegalArgumentException("Cannot serialize value object " + value.getClass().getName(), failure);
                }
            }
            json.append('}');
            return;
        }
        // Numou value objects (Money and identifier wrappers) expose value accessors.
        try {
            var valueMethod = value.getClass().getMethod("value");
            appendValue(json, valueMethod.invoke(value));
            return;
        } catch (NoSuchMethodException ignored) {
            // Continue with well-known Foundation value objects.
        } catch (IllegalAccessException | InvocationTargetException failure) {
            throw new IllegalArgumentException("Cannot serialize value object " + value.getClass().getName(), failure);
        }
        if (value.getClass().getSimpleName().equals("Money")) {
            try {
                json.append("{\"amount\":");
                appendValue(json, value.getClass().getMethod("amount").invoke(value));
                json.append(",\"currency\":");
                appendValue(json, value.getClass().getMethod("currency").invoke(value));
                json.append('}');
                return;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalArgumentException("Cannot serialize Money", failure);
            }
        }
        if (value.getClass().getSimpleName().equals("Currency")) {
            try {
                appendValue(json, value.getClass().getMethod("code").invoke(value));
                return;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalArgumentException("Cannot serialize Currency", failure);
            }
        }
        throw new IllegalArgumentException("Unsupported outbox payload value: " + value.getClass().getName());
    }

    private static String quote(String value) {
        StringBuilder result = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\b' -> result.append("\\b");
                case '\f' -> result.append("\\f");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (c < 0x20) result.append(String.format("\\u%04x", (int) c));
                    else result.append(c);
                }
            }
        }
        return result.append('"').toString();
    }
}
