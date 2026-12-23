package com.dayo.capstone.cadence.cohort.dto.response;

/** skipped: addresses or numbers of people who withdrew consent, who get no invitations. */
public record InviteCodeSendResult(int emailsSent, int smsSent, int skipped) {}
