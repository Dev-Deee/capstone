package com.dayo.capstone.cadence.audit.repository;

import java.util.List;
import java.util.Collection;
import java.time.LocalDateTime;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    // Which of these entities already have a {@code action} row by this actor since {@code since}.
    @Query("SELECT DISTINCT a.entityPublicId FROM AuditLog a WHERE a.actorPublicId = :actor AND a.action = :action "
            + "AND a.entityPublicId IN :entities AND a.createdAt >= :since")
    List<String> findRecordedSince(@Param("actor") String actor, @Param("action") AuditAction action,
                                   @Param("entities") Collection<String> entities, @Param("since") LocalDateTime since);
}