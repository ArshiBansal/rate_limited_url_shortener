package com.example.shortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "link_clicks")
public class LinkClick {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "alias", length = 32, nullable = false, updatable = false)
    private String alias;

    @Column(name = "clicked_at", nullable = false, updatable = false)
    private Instant clickedAt;

    protected LinkClick() {
    }

    public LinkClick(String alias, Instant clickedAt) {
        this.alias = alias;
        this.clickedAt = clickedAt;
    }
}
