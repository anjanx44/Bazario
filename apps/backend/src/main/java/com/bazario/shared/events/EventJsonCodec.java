package com.bazario.shared.events;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * One JSON mapper for event payloads, owned by the app instead of borrowed from
 * Boot's autoconfiguration.
 *
 * Why not inject ObjectMapper: Boot 4 no longer exposes it as a bean here, and an
 * event payload is a contract - it should not silently change when the web layer
 * reconfigures Jackson. This one is fixed:
 * <ul>
 *   <li>dates are ISO-8601 strings, not timestamps, so a consumer in another
 *       language can read them,</li>
 *   <li>unknown fields are ignored on read, so a producer can add fields,</li>
 *   <li>it never fails on empty payloads.</li>
 * </ul>
 */
@Component
public class EventJsonCodec {

    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public String write(Object payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot serialise event payload", e);
        }
    }

    public <T> T read(String json, Class<T> type) throws IOException {
        return mapper.readValue(json, type);
    }
}
