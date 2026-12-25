package com.edlearn.backend.controller;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api/analytics")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class AnalyticsController {

    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final BatchRepository batchRepository;
    private final AttendanceRepository attendanceRepository;
    private final ExamRepository examRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final PortalAccessService accessService;

    public AnalyticsController(UserRepository userRepository,
                               CourseRepository courseRepository,
                               BatchRepository batchRepository,
                               AttendanceRepository attendanceRepository,
                               ExamRepository examRepository,
                               ExamAttemptRepository examAttemptRepository,
                               PortalAccessService accessService) {
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.batchRepository = batchRepository;
        this.attendanceRepository = attendanceRepository;
        this.examRepository = examRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.accessService = accessService;
    }

    @GetMapping("/summary")
    public Map<String, Object> getSummary(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        String instCode = actor.getInstituteCode();
        if (instCode == null || instCode.isBlank()) {
            return emptySummary();
        }

        List<UserEntity> users = userRepository.findByInstituteCodeIgnoreCase(instCode);
        long studentCount = users.stream().filter(u -> "student".equalsIgnoreCase(u.getRole())).count();
        long facultyCount = users.stream().filter(u -> "teacher".equalsIgnoreCase(u.getRole()) || "instructor".equalsIgnoreCase(u.getRole())).count();
        long courseCount = courseRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode).size();
        long batchCount = batchRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode).size();

        List<AttendanceEntity> attendanceRecords = attendanceRepository.findByInstituteCode(instCode);
        long attTotal = attendanceRecords.size();
        long attPresent = attendanceRecords.stream()
                .filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus()) || "LATE".equalsIgnoreCase(a.getStatus()))
                .count();
        Double attendanceRate = attTotal > 0 ? Math.round((attPresent * 1000.0) / attTotal) / 10.0 : null;

        List<ExamEntity> exams = examRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode);
        long submittedAttempts = 0;
        long passedAttempts = 0;
        for (ExamEntity exam : exams) {
            int passing = exam.getPassingMarks() != null ? exam.getPassingMarks() : (int) Math.ceil(exam.getTotalMarks() * 0.4);
            for (ExamAttemptEntity att : examAttemptRepository.findByExamOrderBySubmittedAtDesc(exam)) {
                if ("SUBMITTED".equalsIgnoreCase(att.getStatus())) {
                    submittedAttempts++;
                    if ((att.getObtainedMarks() != null ? att.getObtainedMarks() : 0) >= passing) {
                        passedAttempts++;
                    }
                }
            }
        }
        Double passRate = submittedAttempts > 0 ? Math.round((passedAttempts * 1000.0) / submittedAttempts) / 10.0 : null;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("instituteCode", instCode);
        res.put("totalStudents", studentCount);
        res.put("totalFaculty", facultyCount);
        res.put("totalCourses", courseCount);
        res.put("totalBatches", batchCount);
        res.put("attendanceRate", attendanceRate);
        res.put("hasAttendanceData", attTotal > 0);
        res.put("attendanceTotalRecords", attTotal);
        res.put("totalExams", exams.size());
        res.put("submittedExamAttempts", submittedAttempts);
        res.put("passRate", passRate);
        res.put("hasExamResults", submittedAttempts > 0);
        res.put("facultyToStudentRatio", facultyCount > 0 ? String.format("1:%.1f", (double) studentCount / facultyCount) : null);
        return res;
    }

    @GetMapping("/export/csv")
    public ResponseEntity<byte[]> exportCsv(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        String instCode = actor.getInstituteCode() == null ? "" : actor.getInstituteCode();

        StringBuilder csv = new StringBuilder();
        csv.append("Category,Identifier,Name,Email,Department,Class_or_Course,Role_or_Type,Status,Score_or_Attendance,Extra\r\n");

        if (!instCode.isBlank()) {
            List<UserEntity> users = userRepository.findByInstituteCodeIgnoreCase(instCode);
            for (UserEntity u : users) {
                csv.append(row(
                        "USER",
                        u.getRollNumber() != null ? u.getRollNumber() : (u.getInstructorId() != null ? u.getInstructorId() : u.getId().toString()),
                        u.getName(),
                        u.getEmail(),
                        u.getDepartment(),
                        u.getClassName() != null ? u.getClassName() : u.getCourse(),
                        u.getRole(),
                        u.getStatus(),
                        "",
                        u.getSemester()
                ));
            }

            List<ExamEntity> exams = examRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode);
            for (ExamEntity exam : exams) {
                for (ExamAttemptEntity att : examAttemptRepository.findByExamOrderBySubmittedAtDesc(exam)) {
                    csv.append(row(
                            "EXAM_RESULT",
                            exam.getCourseCode() != null ? exam.getCourseCode() : exam.getId().toString(),
                            att.getStudent() != null ? att.getStudent().getName() : "",
                            att.getStudent() != null ? att.getStudent().getEmail() : "",
                            "",
                            exam.getTitle(),
                            exam.getExamType(),
                            att.getStatus(),
                            (att.getObtainedMarks() != null ? att.getObtainedMarks() : "") + "/" + att.getTotalMarks(),
                            Boolean.TRUE.equals(exam.getResultsReleased()) ? "RELEASED" : "WITHHELD"
                    ));
                }
            }

            List<AttendanceEntity> attendanceRecords = attendanceRepository.findByInstituteCode(instCode);
            for (AttendanceEntity att : attendanceRecords) {
                csv.append(row(
                        "ATTENDANCE",
                        att.getLiveClass() != null ? att.getLiveClass().getId().toString() : "",
                        att.getUser() != null ? att.getUser().getName() : "",
                        att.getUser() != null ? att.getUser().getEmail() : "",
                        "",
                        att.getLiveClass() != null ? att.getLiveClass().getTitle() : "",
                        "LIVE_CLASS",
                        att.getStatus(),
                        att.getDurationMinutes() + " mins",
                        att.getJoinTime() != null ? att.getJoinTime().toString() : ""
                ));
            }
        }

        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"educhain-analytics-" + (instCode.isBlank() ? "report" : instCode) + ".csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(bytes);
    }

    private Map<String, Object> emptySummary() {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("instituteCode", "");
        res.put("totalStudents", 0);
        res.put("totalFaculty", 0);
        res.put("totalCourses", 0);
        res.put("totalBatches", 0);
        res.put("attendanceRate", null);
        res.put("hasAttendanceData", false);
        res.put("attendanceTotalRecords", 0);
        res.put("totalExams", 0);
        res.put("submittedExamAttempts", 0);
        res.put("passRate", null);
        res.put("hasExamResults", false);
        res.put("facultyToStudentRatio", null);
        return res;
    }

    private String row(String... cols) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(escapeCsv(cols[i]));
        }
        sb.append("\r\n");
        return sb.toString();
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        String v = value;
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}
