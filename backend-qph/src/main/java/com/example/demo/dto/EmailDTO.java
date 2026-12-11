package com.example.demo.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmailDTO {

    private Long id;

    @JsonProperty("gmail_id")
    private String gmailId;

    private String source;
    private String sender;
    private String subject;
    private String body;
    private String status;

    @JsonProperty("received_at")
    private LocalDateTime receivedAt;

    @JsonProperty("processed_at")
    private LocalDateTime processedAt;

    @JsonProperty("sale_id")
    private Long saleId;

    @JsonProperty("reply_subject")
    private String replySubject;

    @JsonProperty("reply_body")
    private String replyBody;

    @JsonProperty("reply_mode")
    private String replyMode;

    @JsonProperty("agent_trace")
    private Map<String, Object> agentTrace;

    @JsonProperty("guardian_status")
    private String guardianStatus;

    private String error;
}
