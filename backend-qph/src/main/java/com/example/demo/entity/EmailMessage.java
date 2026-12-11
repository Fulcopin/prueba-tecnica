package com.example.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;

@Entity
@Table(name = "emails")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmailMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "gmail_id", unique = true)
    private String gmailId;

    @Column(nullable = false)
    @Builder.Default
    private String source = "simulated";

    @Column(nullable = false)
    private String sender;

    @Column(nullable = false)
    @Builder.Default
    private String subject = "";

    @Column(nullable = false, columnDefinition = "text")
    private String body;

    @Column(nullable = false)
    @Builder.Default
    private String status = "nuevo";

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Column(name = "sale_id")
    private Long saleId;

    @Column(name = "reply_subject")
    private String replySubject;

    @Column(name = "reply_body", columnDefinition = "text")
    private String replyBody;

    @Column(name = "reply_mode")
    private String replyMode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "agent_trace", columnDefinition = "jsonb")
    private Map<String, Object> agentTrace;

    @Column(name = "guardian_status")
    private String guardianStatus;

    @Column(columnDefinition = "text")
    private String error;
}
