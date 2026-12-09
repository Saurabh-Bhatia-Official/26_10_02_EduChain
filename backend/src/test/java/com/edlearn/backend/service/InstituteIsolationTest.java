package com.edlearn.backend.service;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InstituteIsolationTest {

    @Mock private AnnouncementRepository announcementRepository;
    @Mock private AnnouncementReadRepository announcementReadRepository;
    @Mock private LeaveApplicationRepository leaveRepository;
    @Mock private LeaveApprovalRepository approvalRepository;
    @Mock private PortalNotificationRepository notificationRepository;
    @Mock private UserRepository userRepository;

    @Mock private ClassroomRepository classroomRepository;
    @Mock private ClassroomMemberRepository memberRepository;

    @Mock private LiveClassRepository liveClassRepository;
    @Mock private AttendanceRepository attendanceRepository;

    @Test
    void adminLeavesExcludeNullAndOtherInstituteApplicants() {
        PortalModuleService service = new PortalModuleService(
                announcementRepository, announcementReadRepository, leaveRepository,
                approvalRepository, notificationRepository, userRepository
        );

        UserEntity newAdmin = user("admin", "INST-NEW");
        UserEntity newStudent = user("student", "INST-NEW");
        UserEntity oldStudent = user("student", "INST-OLD");
        UserEntity nullInstStudent = user("student", null);

        LeaveApplicationEntity ownLeave = leave(newStudent);
        LeaveApplicationEntity oldLeave = leave(oldStudent);
        LeaveApplicationEntity nullLeave = leave(nullInstStudent);

        when(leaveRepository.findAll()).thenReturn(List.of(ownLeave, oldLeave, nullLeave));
        when(approvalRepository.findByApplicationOrderByReviewedAtAsc(any())).thenReturn(List.of());

        List<Map<String, Object>> result = service.leaves(newAdmin, null, null, null, null, null);
        assertEquals(1, result.size());
        assertEquals(ownLeave.getId(), result.get(0).get("id"));
    }

    @Test
    void publicClassroomsAndJoinByCodeAreScopedToActorsInstitute() {
        ClassroomService service = new ClassroomService(classroomRepository, memberRepository, userRepository);

        UserEntity newStudent = user("student", "INST-NEW");
        ClassroomEntity oldClassroom = new ClassroomEntity();
        oldClassroom.setId(UUID.randomUUID());
        oldClassroom.setName("Old Institute Class");
        oldClassroom.setInstituteCode("INST-OLD");
        oldClassroom.setInvitationCode("OLDCODE1");
        oldClassroom.setPublic(true);

        when(classroomRepository.findByInvitationCodeIgnoreCase("OLDCODE1")).thenReturn(Optional.of(oldClassroom));

        ResponseStatusException joinErr = assertThrows(ResponseStatusException.class,
                () -> service.joinByInvitationCode(newStudent, "OLDCODE1"));
        assertEquals(HttpStatus.NOT_FOUND, joinErr.getStatusCode());

        assertTrue(service.searchPublicClassrooms(null, null).isEmpty());
        when(classroomRepository.findPublicClassroomsByInstituteCode("INST-NEW")).thenReturn(List.of());
        assertTrue(service.searchPublicClassrooms(newStudent, null).isEmpty());
        verify(classroomRepository).findPublicClassroomsByInstituteCode("INST-NEW");
    }

    @Test
    void upcomingLiveClassesFilterOutOtherInstitutes() {
        LiveClassService service = new LiveClassService(
                liveClassRepository, attendanceRepository, classroomRepository, memberRepository
        );

        UserEntity newStudent = user("student", "INST-NEW");
        ClassroomEntity oldClassroom = new ClassroomEntity();
        oldClassroom.setId(UUID.randomUUID());
        oldClassroom.setName("Old Room");
        oldClassroom.setInstituteCode("INST-OLD");

        LiveClassEntity oldLive = new LiveClassEntity();
        oldLive.setId(UUID.randomUUID());
        oldLive.setClassroom(oldClassroom);
        oldLive.setHostTeacher(user("teacher", "INST-OLD"));
        oldLive.setTitle("Old Live Session");
        oldLive.setStartTime(LocalDateTime.now().plusHours(1));
        oldLive.setEndTime(LocalDateTime.now().plusHours(2));
        oldLive.setStatus("SCHEDULED");

        when(liveClassRepository.findUpcomingByUserId(eq(newStudent.getId()), any())).thenReturn(List.of(oldLive));

        List<Map<String, Object>> result = service.getUpcomingForUser(newStudent);
        assertTrue(result.isEmpty());
    }

    private UserEntity user(String role, String instituteCode) {
        UserEntity u = new UserEntity();
        u.setId(UUID.randomUUID());
        u.setName("User " + role);
        u.setEmail(role + "-" + u.getId() + "@test.edu");
        u.setRole(role);
        u.setInstituteCode(instituteCode);
        u.setStatus("Active");
        return u;
    }

    private LeaveApplicationEntity leave(UserEntity applicant) {
        LeaveApplicationEntity app = new LeaveApplicationEntity();
        ReflectionTestUtils.setField(app, "id", UUID.randomUUID());
        app.setApplicant(applicant);
        app.setLeaveType("Personal");
        app.setStartDate(LocalDate.now());
        app.setEndDate(LocalDate.now().plusDays(1));
        app.setReason("Reason");
        app.setStatus("PENDING");
        return app;
    }
}
