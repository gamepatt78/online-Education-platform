package com.learnspace.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "exam_logs")
public class ExamLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "student", length = 255, nullable = false)
    private String student;

    @Column(name = "event", length = 100, nullable = false)
    private String event;

    @Column(name = "details", columnDefinition = "text")
    private String details;

    @Column(name = "image_url", columnDefinition = "text")
    private String imageUrl;

    @Column(name = "timestamp")
    private Instant timestamp;

    protected ExamLog() {
    }

    public Integer getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public String getStudent() {
        return student;
    }

    public String getEvent() {
        return event;
    }

    public String getDetails() {
        return details;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public Instant getTimestamp() {
        return timestamp;
    }
}
