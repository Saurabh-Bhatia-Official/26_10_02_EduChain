package com.edlearn.backend.controller;

import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.*;
import com.edlearn.backend.service.ClassService;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardControllerTenantTest {
    @Mock private UserRepository userRepository;
    @Mock private InstituteRepository instituteRepository;
    @Mock private ClassroomRepository classroomRepository;
    @Mock private ClassroomMemberRepository classroomMemberRepository;
    @Mock private ClassRepository classRepository;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private CourseRepository courseRepository;
    @Mock private AssignmentRepository assignmentRepository;
    @Mock private AssignmentSubmissionRepository submissionRepository;
    @Mock private BatchRepository batchRepository;
    @Mock private AttendanceRepository attendanceRepository;
    @Mock private ClassService classService;
    @Mock private PortalAccessService accessService;

    @InjectMocks private DashboardController controller;

    private UserEntity admin;

    @BeforeEach
    void setUp() {
        admin = new UserEntity();
        admin.setRole("admin");
        admin.setInstituteCode("INST-NEW");
        when(accessService.require(any(HttpServletRequest.class), eq("admin"))).thenReturn(admin);
        when(classRepository.findByInstituteCode("INST-NEW")).thenReturn(List.of());
        when(userRepository.findByInstituteCodeIgnoreCaseAndRoleIgnoreCaseOrderByCreatedAtDesc("INST-NEW", "student")).thenReturn(List.of());
        when(userRepository.findByInstituteCodeIgnoreCaseAndRoleIgnoreCaseOrderByCreatedAtDesc("INST-NEW", "teacher")).thenReturn(List.of());
        when(userRepository.findByInstituteCodeIgnoreCaseAndRoleIgnoreCaseOrderByCreatedAtDesc("INST-NEW", "instructor")).thenReturn(List.of());
    }

    @Test
    void freshInstituteGetsEmptyTenantMetricsWithoutGlobalFallback() {
        when(batchRepository.countByInstituteCodeIgnoreCase("INST-NEW")).thenReturn(0L);
        when(attendanceRepository.countByInstituteCode("INST-NEW")).thenReturn(0L);
        when(attendanceRepository.countPresentByInstituteCode("INST-NEW")).thenReturn(0L);

        Map<String, Object> stats = dashboardStats();

        assertEquals(0L, stats.get("totalStudents"));
        assertEquals(0L, stats.get("totalInstructors"));
        assertEquals(0L, stats.get("activeBatches"));
        assertEquals(0.0, stats.get("attendanceRate"));
        assertEquals(List.of(), stats.get("recentStudents"));
        assertEquals(List.of(), stats.get("recentInstructors"));
        verify(classRepository).findByInstituteCode("INST-NEW");
        verify(classRepository, never()).findAll();
        verify(userRepository, never()).findAll();
    }

    @Test
    void attendanceRateUsesOnlyInstituteScopedAttendanceCounts() {
        when(batchRepository.countByInstituteCodeIgnoreCase("INST-NEW")).thenReturn(2L);
        when(attendanceRepository.countByInstituteCode("INST-NEW")).thenReturn(5L);
        when(attendanceRepository.countPresentByInstituteCode("INST-NEW")).thenReturn(4L);

        Map<String, Object> stats = dashboardStats();

        assertEquals(2L, stats.get("activeBatches"));
        assertEquals(80.0, stats.get("attendanceRate"));
        verify(attendanceRepository).countByInstituteCode("INST-NEW");
        verify(attendanceRepository).countPresentByInstituteCode("INST-NEW");
    }

    private Map<String, Object> dashboardStats() {
        ResponseEntity<Map<String, Object>> response = controller.getAdminDashboardStats(new MockHttpServletRequest());
        return response.getBody();
    }
}