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
    Page<ShortLink> findAllByOwnerId(String ownerId, Pageable pageable);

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
    @Query(value = """
            update short_links
            set click_count = click_count + 1,
                last_clicked_at = case
                    when last_clicked_at is null or last_clicked_at < :clickedAt then :clickedAt
                    else last_clicked_at
                end
            where alias = :alias
            """, nativeQuery = true)
    int recordClick(@Param("alias") String alias, @Param("clickedAt") Instant clickedAt);
}
