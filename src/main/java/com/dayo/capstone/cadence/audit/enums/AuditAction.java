package com.dayo.capstone.cadence.audit.enums;

/**
 * Every value is either recorded, or reserved for a named feature that will
 * record it. Values are stored as strings and checked by the database
 * (audit_log_action_check); MigrationConstraintsTest keeps the two in step.
 *
 * Recorded:
 *   CREATE, UPDATE, DELETE   changes made through the services
 *   APPROVE, DENY            extension request decisions (ExtensionRequestService)
 *   OVERRIDE                 manual attendance overrides, class and resumption
 *   LOGIN, LOGIN_FAILED,
 *   ACCOUNT_LOCKED, LOGOUT   AuthService
 *   INSTITUTION_CREATED      a new institution founded
 *   CONSENT_GIVEN,
 *   CONSENT_WITHDRAWN        consent given or withdrawn, general or GPS (ConsentService;
 *                            details hold the type and version only)
 *   PLATFORM_ACCESS          a platform admin reading one institution's data in the
 *                            platform console (they are never members and can't
 *                            enter an institution); at most once per admin per
 *                            institution per access-token lifetime (PlatformAccessAuditService)
 * Reserved:
 *   EXPORT                   report exports (PRD Section 10, Part B3)
 */
public enum AuditAction {
    CREATE, UPDATE, DELETE, APPROVE, DENY, OVERRIDE, EXPORT,
    LOGIN, LOGIN_FAILED, LOGOUT, CONSENT_GIVEN, CONSENT_WITHDRAWN, ACCOUNT_LOCKED,
    INSTITUTION_CREATED, PLATFORM_ACCESS
}
