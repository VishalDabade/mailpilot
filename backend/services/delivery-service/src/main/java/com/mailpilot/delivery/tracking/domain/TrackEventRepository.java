package com.mailpilot.delivery.tracking.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TrackEventRepository extends JpaRepository<TrackEvent, UUID> {

    @Modifying
    @Query(
            value = "insert into track_link (job_id, idx, url) values (:job, :idx, :url) on conflict do nothing",
            nativeQuery = true)
    int saveLink(@Param("job") UUID job, @Param("idx") int idx, @Param("url") String url);

    @Query(value = "select count(*) from track_link where job_id = :job", nativeQuery = true)
    long countLinks(@Param("job") UUID job);

    @Query(value = "select url from track_link where job_id = :job and idx = :idx", nativeQuery = true)
    Optional<String> link(@Param("job") UUID job, @Param("idx") int idx);

    long countByMessageId(UUID messageId);

    @Query(
            value = "select count(*) > 0 from track_event where message_id = :m and kind = 'CLICK'"
                    + " and link_idx = :idx and not machine",
            nativeQuery = true)
    boolean clickedBefore(@Param("m") UUID message, @Param("idx") int idx);

    /** A person opened it: counted, and the first time kept. Returns whether it was the first. */
    @Modifying
    @Query(
            value = "update send_message set opens = opens + 1, opened_at = coalesce(opened_at, :at)"
                    + " where id = :m",
            nativeQuery = true)
    int opened(@Param("m") UUID message, @Param("at") Instant at);

    /** A person clicked: counted; a click also means it was opened (the image may have been blocked). */
    @Modifying
    @Query(
            value = "update send_message set clicks = clicks + 1, clicked_at = coalesce(clicked_at, :at),"
                    + " opened_at = coalesce(opened_at, :at) where id = :m",
            nativeQuery = true)
    int clicked(@Param("m") UUID message, @Param("at") Instant at);

    @Query(value = "select opened_at from send_message where id = :m", nativeQuery = true)
    Optional<Instant> openedAt(@Param("m") UUID message);

    /** Unique opened, total opens, unique clicked, total clicks (people only). */
    @Query(
            value = "select count(opened_at), coalesce(sum(opens), 0), count(clicked_at), coalesce(sum(clicks), 0)"
                    + " from send_message where job_id = :job",
            nativeQuery = true)
    List<Object[]> totals(@Param("job") UUID job);

    @Query(
            value = "select kind, count(*) from track_event where job_id = :job and machine group by kind",
            nativeQuery = true)
    List<Object[]> machineCounts(@Param("job") UUID job);

    /** Each link: number, address, people who clicked, clicks (people only). */
    @Query(
            value = "select l.idx, l.url, count(distinct e.message_id), count(e.id) from track_link l"
                    + " left join track_event e on e.job_id = l.job_id and e.link_idx = l.idx"
                    + " and e.kind = 'CLICK' and not e.machine"
                    + " where l.job_id = :job group by l.idx, l.url order by 3 desc, 4 desc, l.idx limit 100",
            nativeQuery = true)
    List<Object[]> links(@Param("job") UUID job);

    @Query(
            value = "select coalesce(device, 'Unknown'), count(distinct message_id) from track_event"
                    + " where job_id = :job and not machine group by 1 order by 2 desc",
            nativeQuery = true)
    List<Object[]> devices(@Param("job") UUID job);

    @Query(
            value = "select browser, count(distinct message_id) from track_event"
                    + " where job_id = :job and not machine and browser is not null group by 1 order by 2 desc"
                    + " limit 8",
            nativeQuery = true)
    List<Object[]> browsers(@Param("job") UUID job);

    @Query(
            value = "select country, count(distinct message_id) from track_event"
                    + " where job_id = :job and not machine and country is not null group by 1 order by 2 desc"
                    + " limit 8",
            nativeQuery = true)
    List<Object[]> countries(@Param("job") UUID job);
}
