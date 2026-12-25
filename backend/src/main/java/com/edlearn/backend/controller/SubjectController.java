package com.edlearn.backend.controller;

import com.edlearn.backend.model.CourseEntity;
import com.edlearn.backend.model.SubjectEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.CourseRepository;
import com.edlearn.backend.repository.SubjectRepository;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/subjects")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class SubjectController {

    private final SubjectRepository subjectRepository;
    private final CourseRepository courseRepository;
    private final PortalAccessService accessService;

    public SubjectController(SubjectRepository subjectRepository,
                             CourseRepository courseRepository,
                             PortalAccessService accessService) {
        this.subjectRepository = subjectRepository;
        this.courseRepository = courseRepository;
        this.accessService = accessService;
    }

    @GetMapping
    public List<Map<String, Object>> listSubjects(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "admin", "institute", "teacher", "instructor", "student");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) return List.of();
        return subjectRepository.findByInstituteCodeIgnoreCaseOrderBySubjectNameAsc(actor.getInstituteCode())
                .stream().map(this::format).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createSubject(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "admin", "institute", "teacher", "instructor");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        String code = Objects.toString(body.get("subjectCode"), "").trim();
        String name = Objects.toString(body.get("subjectName"), "").trim();
        if (code.isEmpty() || name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Subject code and subject name are required.");
        }
        if (subjectRepository.findByInstituteCodeIgnoreCaseAndSubjectCodeIgnoreCase(actor.getInstituteCode(), code).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Subject code already exists in your institute: " + code);
        }

        SubjectEntity subject = new SubjectEntity();
        subject.setInstituteCode(actor.getInstituteCode());
        subject.setSubjectCode(code);
        subject.setSubjectName(name);
        subject.setDepartment(trimOrNull(body.get("department")));
        subject.setSemester(trimOrNull(body.get("semester")));
        if (body.get("credits") instanceof Number n && n.intValue() > 0) {
            subject.setCredits(n.intValue());
        }
        if (body.get("courseId") != null && !body.get("courseId").toString().isBlank()) {
            CourseEntity course = courseRepository.findById(UUID.fromString(body.get("courseId").toString().trim()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(course.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found.");
            }
            subject.setCourse(course);
        }
        subject.setCreatedBy(actor);
        subject.setCreatedAt(LocalDateTime.now());
        return format(subjectRepository.save(subject));
    }

    @PutMapping("/{id}")
    public Map<String, Object> updateSubject(HttpServletRequest request, @PathVariable UUID id, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "admin", "institute", "teacher", "instructor");
        SubjectEntity subject = subjectRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subject not found."));
        requireSameInstitute(actor, subject);

        if (body.containsKey("subjectCode")) {
            String code = Objects.toString(body.get("subjectCode"), "").trim();
            if (!code.isEmpty()) subject.setSubjectCode(code);
        }
        if (body.containsKey("subjectName")) {
            String name = Objects.toString(body.get("subjectName"), "").trim();
            if (!name.isEmpty()) subject.setSubjectName(name);
        }
        if (body.containsKey("department")) subject.setDepartment(trimOrNull(body.get("department")));
        if (body.containsKey("semester")) subject.setSemester(trimOrNull(body.get("semester")));
        if (body.get("credits") instanceof Number n && n.intValue() > 0) {
            subject.setCredits(n.intValue());
        }
        if (body.containsKey("courseId") && body.get("courseId") != null && !body.get("courseId").toString().isBlank()) {
            courseRepository.findById(UUID.fromString(body.get("courseId").toString().trim()))
                    .filter(c -> actor.getInstituteCode().equalsIgnoreCase(c.getInstituteCode()))
                    .ifPresent(subject::setCourse);
        }
        return format(subjectRepository.save(subject));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSubject(HttpServletRequest request, @PathVariable UUID id) {
        UserEntity actor = accessService.require(request, "admin", "institute", "teacher", "instructor");
        SubjectEntity subject = subjectRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Subject not found."));
        requireSameInstitute(actor, subject);
        subjectRepository.delete(subject);
    }

    private void requireSameInstitute(UserEntity actor, SubjectEntity s) {
        if (actor.getInstituteCode() == null || !actor.getInstituteCode().equalsIgnoreCase(s.getInstituteCode())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Subject not found.");
        }
    }

    private String trimOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private Map<String, Object> format(SubjectEntity s) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", s.getId().toString());
        map.put("subjectCode", s.getSubjectCode());
        map.put("subjectName", s.getSubjectName());
        map.put("department", s.getDepartment());
        map.put("semester", s.getSemester());
        map.put("credits", s.getCredits());
        map.put("courseId", s.getCourse() != null ? s.getCourse().getId().toString() : null);
        map.put("courseName", s.getCourse() != null ? s.getCourse().getCourseName() : null);
        map.put("createdAt", s.getCreatedAt() != null ? s.getCreatedAt().toString() : null);
        return map;
    }
}
