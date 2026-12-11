package com.example.demo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderEventDTO {

    private Long id;
    private String eventType;
    private Integer fromStage;
    private Integer toStage;
    private String actor;
    private String detail;
    private LocalDateTime createdAt;
}
