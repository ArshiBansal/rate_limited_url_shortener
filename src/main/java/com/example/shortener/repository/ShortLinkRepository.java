package com.example.shortener.repository;

import com.example.shortener.domain.ShortLink;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface ShortLinkRepository extends JpaRepository<ShortLink, String> {
    Page<ShortLink> findAllByOwnerIdOrderByCreatedAtDesc(String ownerId, Pageable pageable);

    java.util.Optional<ShortLink> findByAliasAndOwnerId(String alias, String ownerId);

    @Query(value = """
            select exists (
                select 1 from short_links
                where alias = :alias and active = true
                  and (expires_at is null or expires_at > :now)
            )
            """, nativeQuery = true)
    boolean existsActiveAndUnexpired(@Param("alias") String alias, @Param("now") Instant now);

    @Modifying
    @Transactional
    @Query("""
            update ShortLink link
            set link.clickCount = link.clickCount + 1,
                link.lastClickedAt = :clickedAt
            where link.alias = :alias
            """)
    int recordClick(@Param("alias") String alias, @Param("clickedAt") Instant clickedAt);
}
