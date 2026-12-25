package com.edlearn.backend.controller;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
import com.edlearn.backend.service.ClassService;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/dashboard")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class DashboardController {

    private final UserRepository userRepository;
    private final InstituteRepository instituteRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassroomMemberRepository classroomMemberRepository;
    private final ClassRepository classRepository;
    private final BatchRepository batchRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final CourseRepository courseRepository;
    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository submissionRepository;
    private final AttendanceRepository attendanceRepository;
    private final ExamRepository examRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ClassService classService;
    private final PortalAccessService accessService;

    public DashboardController(UserRepository userRepository,
                               InstituteRepository instituteRepository,
                               ClassroomRepository classroomRepository,
                               ClassroomMemberRepository classroomMemberRepository,
                               ClassRepository classRepository,
                               BatchRepository batchRepository,
                               EnrollmentRepository enrollmentRepository,
                               CourseRepository courseRepository,
                               AssignmentRepository assignmentRepository,
                               AssignmentSubmissionRepository submissionRepository,
                               AttendanceRepository attendanceRepository,
                               ExamRepository examRepository,
                               ExamAttemptRepository examAttemptRepository,
                               ClassService classService,
                               PortalAccessService accessService) {
        this.userRepository = userRepository;
        this.instituteRepository = instituteRepository;
        this.classroomRepository = classroomRepository;
        this.classroomMemberRepository = classroomMemberRepository;
        this.classRepository = classRepository;
        this.batchRepository = batchRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.courseRepository = courseRepository;
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.attendanceRepository = attendanceRepository;
        this.examRepository = examRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.classService = classService;
        this.accessService = accessService;
    }

    @GetMapping("/institute")
    public ResponseEntity<Map<String, Object>> getInstituteDashboardStats(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "institute", "admin");
        String instituteCode = actor.getInstituteCode();
        if (instituteCode == null || instituteCode.isBlank()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("instituteCode", "");
            empty.put("instituteName", "");
            empty.put("isVerified", false);
            empty.put("verificationStatus", "Pending Verification");
            empty.put("verificationId", "");
            empty.put("academicSession", "");
            empty.put("studentCount", 0);
            empty.put("facultyCount", 0);
            empty.put("departmentCount", 0);
            empty.put("activeCourses", 0);
            empty.put("activeBatches", 0);
            return ResponseEntity.ok(empty);
        }

        Optional<InstituteEntity> instOpt = instituteRepository.findByInstituteCodeIgnoreCase(instituteCode);
        List<UserEntity> instituteUsers = userRepository.findByInstituteCodeIgnoreCase(instituteCode);
        long studentCount = instituteUsers.stream().filter(u -> "student".equalsIgnoreCase(u.getRole())).count();
        long facultyCount = instituteUsers.stream().filter(u -> isInstructorRole(u.getRole())).count();
        List<CourseEntity> courses = courseRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);
        List<BatchEntity> batches = batchRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);

        Set<String> departments = new LinkedHashSet<>();
        for (UserEntity u : instituteUsers) {
            if (u.getDepartment() != null && !u.getDepartment().isBlank()) {
                departments.add(u.getDepartment().trim().toLowerCase(Locale.ROOT));
            }
        }
        for (CourseEntity c : courses) {
            if (c.getDepartment() != null && !c.getDepartment().isBlank()) {
                departments.add(c.getDepartment().trim().toLowerCase(Locale.ROOT));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("instituteCode", instOpt.map(InstituteEntity::getInstituteCode).orElse(instituteCode));
        result.put("instituteName", instOpt.map(InstituteEntity::getInstituteName).orElse(actor.getInstituteName() != null ? actor.getInstituteName() : ""));
        result.put("instituteType", instOpt.map(InstituteEntity::getInstituteType).orElse(""));
        result.put("accreditation", instOpt.map(InstituteEntity::getAccreditation).orElse(""));
        result.put("campusLocation", instOpt.map(InstituteEntity::getCampusLocation).orElse(""));
        result.put("isVerified", instOpt.map(i -> Boolean.TRUE.equals(i.getVerified())).orElse(false));
        result.put("verificationStatus", instOpt.map(InstituteEntity::getVerificationStatus).orElse("Pending Verification"));
        result.put("verificationId", instOpt.map(InstituteEntity::getVerificationId).orElse(""));
        result.put("academicSession", instOpt.map(InstituteEntity::getActiveSemester).orElse(""));
        result.put("verificationDate", instOpt.map(InstituteEntity::getVerificationDate).orElse(""));
        result.put("studentCount", studentCount);
        result.put("facultyCount", facultyCount);
        result.put("departmentCount", departments.size());
        result.put("activeCourses", courses.size());
        result.put("activeBatches", batches.size());
        return ResponseEntity.ok(result);
    }

    @GetMapping("/admin")
    public ResponseEntity<Map<String, Object>> getAdminDashboardStats(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        String instituteCode = actor.getInstituteCode();

        if (instituteCode == null || instituteCode.isBlank()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("totalStudents", 0);
            empty.put("totalInstructors", 0);
            empty.put("totalClasses", 0);
            empty.put("upcomingClasses", 0);
            empty.put("completedClasses", 0);
            empty.put("activeClasses", 0);
            empty.put("activeBatches", 0);
            empty.put("totalCourses", 0);
            empty.put("totalDepartments", 0);
            empty.put("totalInstitutes", 0);
            empty.put("attendanceRate", null);
            empty.put("hasAttendanceData", false);
            empty.put("attendancePresentCount", 0);
            empty.put("attendanceTotalCount", 0);
            empty.put("systemStatus", "Connected");
            empty.put("recentStudents", List.of());
            empty.put("recentInstructors", List.of());
            empty.put("classes", List.of());
            return ResponseEntity.ok(empty);
        }

        List<UserEntity> instituteUsers = userRepository.findByInstituteCodeIgnoreCase(instituteCode);
        List<UserEntity> students = instituteUsers.stream()
                .filter(u -> "student".equalsIgnoreCase(u.getRole()))
                .sorted(Comparator.comparing(UserEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        List<UserEntity> instructors = instituteUsers.stream()
                .filter(u -> isInstructorRole(u.getRole()))
                .sorted(Comparator.comparing(UserEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        List<ClassEntity> instituteClasses = classRepository.findAllByInstituteCode(instituteCode);
        long upcomingClasses = 0;
        long completedClasses = 0;
        for (ClassEntity c : instituteClasses) {
            if (isClassCompleted(c)) {
                completedClasses++;
            } else {
                upcomingClasses++;
            }
        }

        List<BatchEntity> batches = batchRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);
        List<CourseEntity> courses = courseRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);
        Set<String> departments = new LinkedHashSet<>();
        for (UserEntity u : instituteUsers) {
            if (u.getDepartment() != null && !u.getDepartment().isBlank()) {
                departments.add(u.getDepartment().trim().toLowerCase(Locale.ROOT));
            }
        }
        for (CourseEntity c : courses) {
            if (c.getDepartment() != null && !c.getDepartment().isBlank()) {
                departments.add(c.getDepartment().trim().toLowerCase(Locale.ROOT));
            }
        }

        List<AttendanceEntity> attendanceRecords = attendanceRepository.findByInstituteCode(instituteCode);
        long totalAttendance = attendanceRecords.size();
        long presentAttendance = attendanceRecords.stream()
                .filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus()) || "LATE".equalsIgnoreCase(a.getStatus()))
                .count();
        Double attendanceRate = totalAttendance > 0
                ? Math.round((presentAttendance * 1000.0) / totalAttendance) / 10.0
                : null;

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalStudents", students.size());
        stats.put("totalInstructors", instructors.size());
        stats.put("totalClasses", instituteClasses.size());
        stats.put("upcomingClasses", upcomingClasses);
        stats.put("completedClasses", completedClasses);
        stats.put("activeClasses", batches.size());
        stats.put("activeBatches", batches.size());
        stats.put("totalCourses", courses.size());
        stats.put("totalDepartments", departments.size());
        stats.put("totalInstitutes", instituteRepository.findByInstituteCodeIgnoreCase(instituteCode).isPresent() ? 1 : 0);
        stats.put("attendanceRate", attendanceRate);
        stats.put("hasAttendanceData", totalAttendance > 0);
        stats.put("attendancePresentCount", presentAttendance);
        stats.put("attendanceTotalCount", totalAttendance);
        stats.put("systemStatus", "Connected");
        stats.put("recentStudents", students.stream().limit(6).collect(Collectors.toList()));
        stats.put("recentInstructors", instructors.stream().limit(6).collect(Collectors.toList()));
        stats.put("classes", instituteClasses.stream().map(c -> classService.formatClass(c, actor)).collect(Collectors.toList()));

        return ResponseEntity.ok(stats);
    }

    @GetMapping(value = {"/instructor", "/instructor/{id}"})
    public ResponseEntity<Map<String, Object>> getInstructorDashboardStats(HttpServletRequest request, @PathVariable(required = false) String id) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        UserEntity targetInstructor = actor;
        if (id != null && !id.isBlank() && "admin".equalsIgnoreCase(actor.getRole())) {
            try {
                Optional<UserEntity> found = userRepository.findById(UUID.fromString(id));
                if (found.isPresent() && sameInstitute(actor, found.get())) {
                    targetInstructor = found.get();
                }
            } catch (Exception ignored) {}
        }

        List<ClassEntity> instructorClasses = classRepository.findByInstructorIdOrderByCreatedAtDesc(targetInstructor.getId());
        long totalClasses = instructorClasses.size();
        long upcomingClasses = 0;
        long completedClasses = 0;

        for (ClassEntity c : instructorClasses) {
            if (isClassCompleted(c)) {
                completedClasses++;
            } else {
                upcomingClasses++;
            }
        }

        List<CourseEntity> courses = courseRepository.findByInstructorIdOrderByCreatedAtDesc(targetInstructor.getId());
        Set<UUID> enrolledStudentIds = new HashSet<>();
        for (CourseEntity course : courses) {
            for (EnrollmentEntity e : enrollmentRepository.findByCourseId(course.getId())) {
                if (e.getStudent() != null) {
                    enrolledStudentIds.add(e.getStudent().getId());
                }
            }
        }
        long totalEnrolledStudents = enrolledStudentIds.size();
        if (totalEnrolledStudents == 0) {
            totalEnrolledStudents = classroomRepository.findAllClassroomsByUserId(targetInstructor.getId()).stream()
                    .mapToLong(c -> classroomMemberRepository.countActiveStudents(c.getId())).sum();
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalClasses", totalClasses);
        stats.put("totalClassesCreated", totalClasses);
        stats.put("upcomingClasses", upcomingClasses);
        stats.put("upcomingLectures", upcomingClasses);
        stats.put("completedClasses", completedClasses);
        stats.put("totalStudents", totalEnrolledStudents);
        stats.put("totalEnrolledStudents", totalEnrolledStudents);
        stats.put("assignedCourses", courses.size());
        stats.put("pendingAssignments", assignmentRepository.countByInstructorId(targetInstructor.getId()));
        stats.put("averageClassRating", null); // No student rating records exist in schema

        final UserEntity instructorForFormat = targetInstructor;
        List<Map<String, Object>> formattedClasses = instructorClasses.stream()
                .map(c -> classService.formatClass(c, instructorForFormat))
                .collect(Collectors.toList());
        stats.put("classes", formattedClasses);

        return ResponseEntity.ok(stats);
    }

    @GetMapping("/student")
    public ResponseEntity<Map<String, Object>> getStudentDashboardStats(HttpServletRequest request) {
        UserEntity student = accessService.require(request, "student");

        List<EnrollmentEntity> enrollments = enrollmentRepository.findByStudentId(student.getId());
        long totalEnrolledCourses = enrollments.stream()
                .map(EnrollmentEntity::getCourse)
                .filter(Objects::nonNull)
                .map(CourseEntity::getId)
                .distinct()
                .count();

        List<Map<String, Object>> studentClasses = classService.getStudentClasses(student);
        long upcomingLiveClasses = studentClasses.stream()
                .filter(c -> "Upcoming".equalsIgnoreCase((String) c.get("status")) || "Live".equalsIgnoreCase((String) c.get("status")))
                .count();
        long completedClasses = studentClasses.stream()
                .filter(c -> "Completed".equalsIgnoreCase((String) c.get("status")))
                .count();

        Map<String, Object> nextScheduledClass = studentClasses.stream()
                .filter(c -> "Upcoming".equalsIgnoreCase((String) c.get("status")) || "Live".equalsIgnoreCase((String) c.get("status")))
                .findFirst()
                .orElse(null);

        // Real attendance stats for this student
        List<AttendanceEntity> attendanceRecords = attendanceRepository.findByUserIdOrderByJoinTimeDesc(student.getId());
        long totalAttendanceSessions = attendanceRecords.size();
        long presentSessions = attendanceRecords.stream()
                .filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus()) || "LATE".equalsIgnoreCase(a.getStatus()))
                .count();
        Double attendanceRate = totalAttendanceSessions > 0
                ? Math.round((presentSessions * 1000.0) / totalAttendanceSessions) / 10.0
                : null;

        // Real exams count & average score from released results
        List<ExamEntity> publishedExams = (student.getInstituteCode() == null || student.getInstituteCode().isBlank())
                ? List.of()
                : examRepository.findByInstituteCodeIgnoreCaseAndStatusIgnoreCaseOrderByCreatedAtDesc(student.getInstituteCode(), "Published")
                .stream()
                .filter(e -> isExamAssignedToStudent(student, enrollments, e))
                .toList();

        long upcomingExamsCount = 0;
        double obtainedTotal = 0;
        double maxTotal = 0;
        long releasedExamCount = 0;
        String nextExamTitle = null;

        for (ExamEntity exam : publishedExams) {
            Optional<ExamAttemptEntity> attemptOpt = examAttemptRepository.findByExamAndStudent(exam, student);
            if (attemptOpt.isEmpty() || "IN_PROGRESS".equalsIgnoreCase(attemptOpt.get().getStatus())) {
                upcomingExamsCount++;
                if (nextExamTitle == null) nextExamTitle = exam.getTitle();
            } else if ("SUBMITTED".equalsIgnoreCase(attemptOpt.get().getStatus()) && exam.getResultsReleased()) {
                releasedExamCount++;
                obtainedTotal += attemptOpt.get().getObtainedMarks() != null ? attemptOpt.get().getObtainedMarks() : 0;
                maxTotal += attemptOpt.get().getTotalMarks();
            }
        }
        Double averageExamPercentage = (releasedExamCount > 0 && maxTotal > 0)
                ? Math.round((obtainedTotal * 1000.0) / maxTotal) / 10.0
                : null;

        // Fetch assignment notifications / alerts for student
        List<Map<String, Object>> notifications = new ArrayList<>();
        Set<UUID> seenAssignments = new HashSet<>();
        List<AssignmentEntity> relevantAssignments = new ArrayList<>();
        List<UUID> batchIds = enrollments.stream().map(EnrollmentEntity::getBatch).filter(Objects::nonNull).map(BatchEntity::getId).toList();
        List<UUID> courseIds = enrollments.stream().map(EnrollmentEntity::getCourse).filter(Objects::nonNull).map(CourseEntity::getId).toList();
        if (!batchIds.isEmpty()) {
            for (AssignmentEntity a : assignmentRepository.findPublishedByBatchIdIn(batchIds)) {
                if (seenAssignments.add(a.getId())) relevantAssignments.add(a);
            }
        }
        if (!courseIds.isEmpty()) {
            for (AssignmentEntity a : assignmentRepository.findPublishedByCourseIdIn(courseIds)) {
                if (seenAssignments.add(a.getId())) relevantAssignments.add(a);
            }
        }
        for (ClassroomMemberEntity m : classroomMemberRepository.findByUserIdAndStatus(student.getId(), "ACTIVE")) {
            for (AssignmentEntity a : assignmentRepository.findByClassroomIdAndStatusOrderByDueDateAsc(m.getClassroom().getId(), "PUBLISHED")) {
                if (seenAssignments.add(a.getId())) relevantAssignments.add(a);
            }
        }

        for (AssignmentEntity a : relevantAssignments) {
            Optional<AssignmentSubmissionEntity> sub = submissionRepository.findByAssignmentIdAndStudentId(a.getId(), student.getId());
            if (sub.isEmpty()) {
                Map<String, Object> notif = new HashMap<>();
                notif.put("type", "NEW_ASSIGNMENT");
                notif.put("title", "New Assignment Published: " + a.getTitle());
                notif.put("message", "Due on " + (a.getDueDate() != null ? a.getDueDate().toString() : "TBD"));
                notif.put("assignmentId", a.getId().toString());
                notifications.add(notif);
            } else if ("Evaluated".equalsIgnoreCase(sub.get().getStatus()) || "GRADED".equalsIgnoreCase(sub.get().getStatus()) || "RETURNED".equalsIgnoreCase(sub.get().getStatus())) {
                Map<String, Object> notif = new HashMap<>();
                notif.put("type", "EVALUATED");
                notif.put("title", "Assignment Evaluated: " + a.getTitle());
                notif.put("message", "Marks: " + sub.get().getMarksObtained() + " / " + a.getMaximumMarks());
                notif.put("assignmentId", a.getId().toString());
                notifications.add(notif);
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalEnrolledCourses", totalEnrolledCourses);
        stats.put("upcomingLiveClasses", upcomingLiveClasses);
        stats.put("completedClasses", completedClasses);
        stats.put("nextScheduledClass", nextScheduledClass);
        stats.put("attendanceRate", attendanceRate);
        stats.put("hasAttendanceData", totalAttendanceSessions > 0);
        stats.put("attendancePresentCount", presentSessions);
        stats.put("attendanceTotalCount", totalAttendanceSessions);
        stats.put("upcomingExams", upcomingExamsCount);
        stats.put("nextExamTitle", nextExamTitle);
        stats.put("releasedExamCount", releasedExamCount);
        stats.put("averageExamPercentage", averageExamPercentage);
        stats.put("assignmentNotifications", notifications);
        stats.put("classes", studentClasses);

        return ResponseEntity.ok(stats);
    }

    private boolean isInstructorRole(String role) {
        return "teacher".equalsIgnoreCase(role) || "instructor".equalsIgnoreCase(role);
    }

    private boolean sameInstitute(UserEntity a, UserEntity b) {
        return a.getInstituteCode() != null && b.getInstituteCode() != null
                && a.getInstituteCode().equalsIgnoreCase(b.getInstituteCode());
    }

    private boolean isExamAssignedToStudent(UserEntity student, List<EnrollmentEntity> enrollments, ExamEntity exam) {
        String assignedClass = exam.getClassName() == null ? "" : exam.getClassName().trim();
        String studentClass = student.getClassName() == null ? "" : student.getClassName().trim();
        if (!assignedClass.isEmpty() && !studentClass.isEmpty() && assignedClass.equalsIgnoreCase(studentClass)) {
            return true;
        }
        String courseCode = exam.getCourseCode() == null ? "" : exam.getCourseCode().trim();
        String courseName = exam.getCourseName() == null ? "" : exam.getCourseName().trim();
        for (EnrollmentEntity e : enrollments) {
            if (e.getCourse() != null) {
                if (!courseCode.isEmpty() && e.getCourse().getCourseCode() != null && courseCode.equalsIgnoreCase(e.getCourse().getCourseCode().trim())) {
                    return true;
                }
                if (!courseName.isEmpty() && e.getCourse().getCourseName() != null && courseName.equalsIgnoreCase(e.getCourse().getCourseName().trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isClassCompleted(ClassEntity c) {
        if ("Completed".equalsIgnoreCase(c.getStatus())) return true;
        try {
            LocalDate date = LocalDate.parse(c.getClassDate().trim());
            LocalTime end = LocalTime.parse(c.getEndTime().trim());
            LocalDateTime endDateTime = LocalDateTime.of(date, end);
            return LocalDateTime.now().isAfter(endDateTime);
        } catch (Exception e) {
            return false;
        }
    }
}
