package com.dayo.capstone.cadence.consent;

import com.dayo.capstone.cadence.audit.enums.AuditAction;
import com.dayo.capstone.cadence.audit.model.AuditLog;
import com.dayo.capstone.cadence.audit.repository.AuditLogRepository;
import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.security.model.StaffInviteToken;
import com.dayo.capstone.cadence.security.service.JwtService;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

abstract class ConsentTestSupport extends IntegrationTestBase {

    @Autowired JwtService jwtService;
    @Autowired AuditLogRepository auditLogs;

    /** Creates an invite directly so the test knows the raw token (normally only emailed). */
    String rawInvite(Institution inst, User invitedBy, String email, Role role) {
        String raw = UUID.randomUUID().toString();
        StaffInviteToken t = new StaffInviteToken();
        t.setInstitution(inst);
        t.setEmail(email.toLowerCase());
        t.setRole(role);
        t.setFirstName("New");
        t.setLastName("Person");
        t.setPhoneNumber("+234" + String.format("%010d", System.nanoTime() % 10_000_000_000L));
        t.setInvitedBy(invitedBy);
        t.setTokenHash(jwtService.hashToken(raw));
        t.setExpiresAt(LocalDateTime.now().plusDays(7));
        inviteRepository.save(t);
        return raw;
    }

    List<AuditLog> consentRows(UUID userPublicId) {
        return auditLogs.findAll().stream()
                .filter(a -> userPublicId.toString().equals(a.getEntityPublicId()))
                .filter(a -> a.getAction() == AuditAction.CONSENT_GIVEN || a.getAction() == AuditAction.CONSENT_WITHDRAWN)
                .toList();
    }

    long count(UUID userPublicId, AuditAction action, String type) {
        return consentRows(userPublicId).stream()
                .filter(a -> a.getAction() == action && a.getAfterState().contains("\"type\":\"" + type + "\""))
                .count();
    }

    User reload(User u) {
        return userRepository.findById(u.getId()).orElseThrow();
    }
}
