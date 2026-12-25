package com.edlearn.backend.controller;

import com.edlearn.backend.model.AttendanceEntity;
import com.edlearn.backend.model.ClassroomEntity;
import com.edlearn.backend.model.LiveClassEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.AttendanceRepository;
import com.edlearn.backend.repository.LiveClassRepository;
import com.edlearn.backend.repository.UserRepository;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/attendance")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class AttendanceController {

    private final AttendanceRepository attendanceRepository;
    private final LiveClassRepository liveClassRepository;
    private final UserRepository userRepository;
    private final PortalAccessService accessService;

    public AttendanceController(AttendanceRepository attendanceRepository,
                                LiveClassRepository liveClassRepository,
                                UserRepository userRepository,
                                PortalAccessService accessService) {
        this.attendanceRepository = attendanceRepository;
        this.liveClassRepository = liveClassRepository;
        this.userRepository = userRepository;
        this.accessService = accessService;
    }

    @GetMapping("/my")
    public Map<String, Object> getMyAttendance(HttpServletRequest request) {
        UserEntity student = accessService.require(request, "student");
        List<AttendanceEntity> records = attendanceRepository.findByUserIdOrderByJoinTimeDesc(student.getId());

        long totalSessions = records.size();
        long presentSessions = 0;
        long absentSessions = 0;
        long lateSessions = 0;

        Map<String, int[]> bySubject = new LinkedHashMap<>();
        List<Map<String, Object>> history = new ArrayList<>();

        for (AttendanceEntity a : records) {
            String status = a.getStatus() != null ? a.getStatus().toUpperCase(Locale.ROOT) : "ABSENT";
            boolean countedPresent = "PRESENT".equals(status) || "LATE".equals(status);
            if ("PRESENT".equals(status)) presentSessions++;
            else if ("LATE".equals(status)) lateSessions++;
            else absentSessions++;

            ClassroomEntity classroom = a.getLiveClass() != null ? a.getLiveClass().getClassroom() : null;
            String subjectName = (classroom != null && classroom.getSubject() != null && !classroom.getSubject().isBlank())
                    ? classroom.getSubject()
                    : (classroom != null ? classroom.getName() : "General");
            int[] counts = bySubject.computeIfAbsent(subjectName, k -> new int[2]);
            counts[0]++; // held
            if (countedPresent) counts[1]++; // attended

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId().toString());
            row.put("subject", subjectName);
            row.put("classTitle", a.getLiveClass() != null ? a.getLiveClass().getTitle() : "");
            row.put("classroomName", classroom != null ? classroom.getName() : "");
            row.put("status", status);
            row.put("joinTime", a.getJoinTime() != null ? a.getJoinTime().toString() : null);
            row.put("leaveTime", a.getLeaveTime() != null ? a.getLeaveTime().toString() : null);
            row.put("durationMinutes", a.getDurationMinutes());
            history.add(row);
        }

        List<Map<String, Object>> subjects = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : bySubject.entrySet()) {
            int held = entry.getValue()[0];
            int attended = entry.getValue()[1];
            double rate = held > 0 ? Math.round((attended * 1000.0) / held) / 10.0 : 0.0;
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", entry.getKey());
            s.put("held", held);
            s.put("attended", attended);
            s.put("absent", held - attended);
            s.put("rate", rate);
            subjects.add(s);
        }

        long attendedTotal = presentSessions + lateSessions;
        Double overallRate = totalSessions > 0 ? Math.round((attendedTotal * 1000.0) / totalSessions) / 10.0 : null;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("hasData", totalSessions > 0);
        res.put("totalSessions", totalSessions);
        res.put("presentCount", presentSessions);
        res.put("lateCount", lateSessions);
        res.put("absentCount", absentSessions);
        res.put("overallRate", overallRate);
        res.put("eligible", totalSessions == 0 || (overallRate != null && overallRate >= 75.0));
        res.put("subjects", subjects);
        res.put("records", history);
        return res;
    }

    @PostMapping("/mark")
    public Map<String, Object> markAttendance(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        UUID liveClassId = UUID.fromString(Objects.toString(body.get("liveClassId"), "").trim());
        UUID studentId = UUID.fromString(Objects.toString(body.get("studentId"), "").trim());
        String status = Objects.toString(body.get("status"), "PRESENT").trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PRESENT", "ABSENT", "LATE", "EXCUSED").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status must be PRESENT, ABSENT, LATE, or EXCUSED.");
        }

        LiveClassEntity liveClass = liveClassRepository.findById(liveClassId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Live class not found."));
        ClassroomEntity classroom = liveClass.getClassroom();
        if (actor.getInstituteCode() == null || classroom == null
                || !actor.getInstituteCode().equalsIgnoreCase(classroom.getInstituteCode())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Live class not found.");
        }
        UserEntity student = userRepository.findById(studentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found."));
        if (!actor.getInstituteCode().equalsIgnoreCase(student.getInstituteCode())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found.");
        }

        AttendanceEntity att = attendanceRepository.findByLiveClassIdAndUserId(liveClassId, studentId)
                .orElseGet(() -> {
                    AttendanceEntity e = new AttendanceEntity();
                    e.setLiveClass(liveClass);
                    e.setUser(student);
                    return e;
                });
        att.setStatus(status);
        if (("PRESENT".equals(status) || "LATE".equals(status)) && att.getJoinTime() == null) {
            att.setJoinTime(LocalDateTime.now());
        }
        AttendanceEntity saved = attendanceRepository.save(att);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", saved.getId().toString());
        res.put("liveClassId", liveClassId.toString());
        res.put("studentId", studentId.toString());
        res.put("status", saved.getStatus());
        return res;
    }

    @GetMapping("/summary")
    public Map<String, Object> getInstituteAttendanceSummary(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        String instCode = actor.getInstituteCode();
        if (instCode == null || instCode.isBlank()) {
            return Map.of("hasData", false, "totalRecords", 0, "presentCount", 0, "absentCount", 0, "attendanceRate", 0.0);
        }
        List<AttendanceEntity> records = attendanceRepository.findByInstituteCode(instCode);
        long total = records.size();
        long present = records.stream()
                .filter(a -> "PRESENT".equalsIgnoreCase(a.getStatus()) || "LATE".equalsIgnoreCase(a.getStatus()))
                .count();
        Double rate = total > 0 ? Math.round((present * 1000.0) / total) / 10.0 : null;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("hasData", total > 0);
        res.put("totalRecords", total);
        res.put("presentCount", present);
        res.put("absentCount", total - present);
        res.put("attendanceRate", rate);
        return res;
    }
}
