package com.example.shortener.repository;

import com.example.shortener.domain.LinkClick;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public interface LinkClickRepository extends JpaRepository<LinkClick, Long> {
    @Modifying
    @Transactional
    @Query("delete from LinkClick click where click.alias = :alias")
    int deleteAllByAlias(@Param("alias") String alias);

    @Modifying
    @Transactional
    @Query("delete from LinkClick click where click.clickedAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query(value = "insert into link_clicks (alias, clicked_at) values (:alias, :clickedAt)", nativeQuery = true)
    void recordClick(@Param("alias") String alias, @Param("clickedAt") Instant clickedAt);

    @Query(value = """
            select cast(clicked_at at time zone 'UTC' as date) as day, count(*) as clicks
            from link_clicks
            where alias = :alias and clicked_at >= :from
            group by cast(clicked_at at time zone 'UTC' as date)
            order by day
            """, nativeQuery = true)
    List<DailyClickCount> findDailyClicks(@Param("alias") String alias, @Param("from") Instant from);

    @Query(value = """
            select cast(clicked_at at time zone 'UTC' as date) as day, count(*) as clicks
            from link_clicks
            where alias = :alias and clicked_at >= :from and clicked_at < :until
            group by cast(clicked_at at time zone 'UTC' as date)
            order by day
            """, nativeQuery = true)
    List<DailyClickCount> findDailyClicksBetween(
            @Param("alias") String alias,
            @Param("from") Instant from,
            @Param("until") Instant until);

    interface DailyClickCount {
        LocalDate getDay();

        long getClicks();
    }
}
