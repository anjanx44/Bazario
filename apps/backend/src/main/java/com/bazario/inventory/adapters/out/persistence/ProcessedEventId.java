package com.bazario.inventory.adapters.out.persistence;

import lombok.*;

import java.io.Serializable;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class ProcessedEventId implements Serializable {
    private String eventId;
    private String consumerGroup;
}
