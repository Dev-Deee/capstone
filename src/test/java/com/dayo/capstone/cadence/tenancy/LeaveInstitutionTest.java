package com.dayo.capstone.cadence.tenancy;

import com.dayo.capstone.cadence.institution.model.Institution;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.user.enums.Role;
import com.dayo.capstone.cadence.user.model.User;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A member leaves the institution they're signed in to. This failed with a
 * LazyInitializationException (500) and the membership stayed.
 */
class LeaveInstitutionTest extends IntegrationTestBase {

    @Test
    void aStudentCanLeaveTheirInstitution() {
        Institution inst = institution("Leaving School");
        User student = user("leaver");
        member(student, inst, Role.STUDENT);
        String token = login(student);

        assertThat(call("POST", "/api/users/me/leave-institution", null, token).status()).isEqualTo(204);
        assertThat(membershipRepository.findAll())
                .noneMatch(m -> m.getUser().getId().equals(student.getId()) && m.getInstitution().getId().equals(inst.getId()));
    }
}
