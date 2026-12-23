package com.dayo.capstone.cadence.audit.service;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.repository.AuditLogRepository;
import com.dayo.capstone.cadence.user.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Platform admins are never members of an institution and can't enter one, but
 * the platform console shows some of each institution's data (its owner's name
 * and email; override review flags routed to them). Each such read is recorded
 * as PLATFORM_ACCESS on the institution, at most once per admin per institution
 * per access-token lifetime, so every signed-in session leaves at least one row
 * per institution it looked at, without a row per request. The details hold only
 * which console view it was.
 */
@Service
@RequiredArgsConstructor
public class PlatformAccessAuditService {

    private final AuditLogRepository auditLogRepository;
    private final AuditLogService auditLogService;

    @Value("${app.jwt.access-token-expiry-ms:900000}")
    private long windowMs;

    // Called from the platform controllers, outside any transaction.
    @Transactional
    public void record(User platformAdmin, Collection<UUID> institutionPublicIds, String view) {
        if (institutionPublicIds.isEmpty()) return;
        Set<String> ids = new HashSet<>();
        institutionPublicIds.forEach(id -> ids.add(id.toString()));
        String actor = platformAdmin.getPublicId().toString();
        LocalDateTime since = LocalDateTime.now().minus(Duration.ofMillis(windowMs));
        List<String> done = auditLogRepository.findRecordedSince(actor, AuditAction.PLATFORM_ACCESS, ids, since);
        ids.removeAll(done);
        for (String id : ids.stream().sorted().toList()) {
            auditLogService.log(platformAdmin.getPublicId(), "[PLATFORM_ADMIN]", AuditAction.PLATFORM_ACCESS,
                    "Institution", UUID.fromString(id), null, "{\"view\":\"" + view + "\"}");
        }
    }
}
