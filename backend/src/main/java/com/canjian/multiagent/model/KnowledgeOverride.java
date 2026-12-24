package com.canjian.multiagent.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "knowledge_overrides", uniqueConstraints =
        @UniqueConstraint(name = "uk_knowledge_kind_key", columnNames = {"entry_kind", "entry_key"}))
public class KnowledgeOverride {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "entry_kind", nullable = false, length = 24)
    private String kind;

    @Column(name = "entry_key", nullable = false, length = 256)
    private String entryKey;

    @Column(nullable = false, length = 120)
    private String title;

    @Column(nullable = false, length = 32)
    private String category;

    @Lob @Column(nullable = false)
    private String content;

    @Column(nullable = false)
    private boolean custom;

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist @PreUpdate
    public void touch() { updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getEntryKey() { return entryKey; }
    public void setEntryKey(String entryKey) { this.entryKey = entryKey; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public boolean isCustom() { return custom; }
    public void setCustom(boolean custom) { this.custom = custom; }
    public Instant getUpdatedAt() { return updatedAt; }
}
