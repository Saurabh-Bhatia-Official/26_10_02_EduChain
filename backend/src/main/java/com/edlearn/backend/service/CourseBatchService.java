package com.edlearn.backend.service;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CourseBatchService {

    private final CourseRepository courseRepository;
    private final BatchRepository batchRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CourseBatchService(CourseRepository courseRepository,
                              BatchRepository batchRepository,
                              EnrollmentRepository enrollmentRepository,
                              UserRepository userRepository,
                              StudentProfileRepository studentProfileRepository) {
        this.courseRepository = courseRepository;
        this.batchRepository = batchRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.studentProfileRepository = studentProfileRepository;
    }

    private void requireSameInstitute(UserEntity actor, String targetInstituteCode, String notFoundMessage) {
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()
                || targetInstituteCode == null || targetInstituteCode.isBlank()
                || !actor.getInstituteCode().equalsIgnoreCase(targetInstituteCode)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, notFoundMessage);
        }
    }

    // ================= Courses =================
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllCourses(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) {
            return List.of();
        }
        return courseRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode)
                .stream().map(this::formatCourse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCourseById(UserEntity actor, UUID id) {
        CourseEntity course = courseRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");
        return formatCourse(course);
    }

    @Transactional
    public Map<String, Object> createCourse(UserEntity actor, Map<String, Object> body) {
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        String name = (String) body.get("courseName");
        if (name == null || name.trim().isEmpty()) {
            name = (String) body.get("name");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Course name is required.");
        }

        CourseEntity course = new CourseEntity();
        course.setCourseName(name.trim());
        String code = body.get("courseCode") != null ? body.get("courseCode").toString().trim()
                : (body.get("code") != null ? body.get("code").toString().trim() : null);
        course.setCourseCode(code != null && !code.isBlank() ? code : "CRS-" + (100 + new Random().nextInt(900)));
        course.setDescription(body.get("description") != null ? body.get("description").toString() : null);
        course.setThumbnailUrl(body.get("thumbnailUrl") != null ? body.get("thumbnailUrl").toString() : null);
        course.setDepartment(trimOrNull(body.get("department")));
        course.setSemester(trimOrNull(body.get("semester")));
        if (body.get("credits") instanceof Number n) {
            course.setCredits(n.intValue());
        } else if (body.get("credits") != null) {
            try {
                course.setCredits(Integer.parseInt(body.get("credits").toString().trim()));
            } catch (NumberFormatException ignored) {}
        }
        if (body.containsKey("syllabus") || body.containsKey("syllabusUnits")) {
            Object rawSyllabus = body.containsKey("syllabus") ? body.get("syllabus") : body.get("syllabusUnits");
            course.setSyllabusJson(serializeSyllabus(rawSyllabus));
        }
        course.setInstituteCode(actor.getInstituteCode());

        // Strict instructor relationship: validate instructor belongs to same institute
        if (body.get("instructorId") != null && !body.get("instructorId").toString().isBlank()) {
            try {
                UUID insUuid = UUID.fromString(body.get("instructorId").toString().trim());
                UserEntity ins = userRepository.findById(insUuid)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found."));
                if (!actor.getInstituteCode().equalsIgnoreCase(ins.getInstituteCode())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Instructor does not belong to your institute.");
                }
                course.setInstructor(ins);
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid instructorId.");
            }
        } else if ("instructor".equalsIgnoreCase(actor.getRole()) || "teacher".equalsIgnoreCase(actor.getRole())) {
            course.setInstructor(actor);
        }

        CourseEntity saved = courseRepository.save(course);

        String defaultBatchName = (String) body.get("defaultBatchName");
        if (defaultBatchName != null && !defaultBatchName.isBlank()) {
            BatchEntity batch = new BatchEntity(defaultBatchName.trim(), saved);
            batch.setInstituteCode(actor.getInstituteCode());
            batchRepository.save(batch);
        }

        return formatCourse(saved);
    }

    @Transactional
    public Map<String, Object> updateCourse(UserEntity actor, UUID id, Map<String, Object> body) {
        CourseEntity course = courseRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");

        if (!"admin".equalsIgnoreCase(actor.getRole())
                && (course.getInstructor() == null || !course.getInstructor().getId().equals(actor.getId()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only update courses assigned to you.");
        }

        if (body.get("courseName") != null || body.get("name") != null) {
            String newName = Objects.toString(body.getOrDefault("courseName", body.get("name")), "").trim();
            if (!newName.isEmpty()) course.setCourseName(newName);
        }
        if (body.get("courseCode") != null || body.get("code") != null) {
            String newCode = Objects.toString(body.getOrDefault("courseCode", body.get("code")), "").trim();
            if (!newCode.isEmpty()) course.setCourseCode(newCode);
        }
        if (body.containsKey("description")) course.setDescription(trimOrNull(body.get("description")));
        if (body.containsKey("thumbnailUrl")) course.setThumbnailUrl(trimOrNull(body.get("thumbnailUrl")));
        if (body.containsKey("department")) course.setDepartment(trimOrNull(body.get("department")));
        if (body.containsKey("semester")) course.setSemester(trimOrNull(body.get("semester")));
        if (body.containsKey("credits")) {
            if (body.get("credits") instanceof Number n) {
                course.setCredits(n.intValue());
            } else if (body.get("credits") != null) {
                try {
                    course.setCredits(Integer.parseInt(body.get("credits").toString().trim()));
                } catch (NumberFormatException ignored) {}
            }
        }
        if (body.containsKey("syllabus") || body.containsKey("syllabusUnits")) {
            Object rawSyllabus = body.containsKey("syllabus") ? body.get("syllabus") : body.get("syllabusUnits");
            course.setSyllabusJson(serializeSyllabus(rawSyllabus));
        }
        course.setUpdatedAt(LocalDateTime.now());

        if (body.containsKey("instructorId") && body.get("instructorId") != null && !body.get("instructorId").toString().isBlank()) {
            try {
                UUID insUuid = UUID.fromString(body.get("instructorId").toString().trim());
                UserEntity ins = userRepository.findById(insUuid)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found."));
                if (!actor.getInstituteCode().equalsIgnoreCase(ins.getInstituteCode())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Instructor does not belong to your institute.");
                }
                course.setInstructor(ins);
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid instructorId.");
            }
        }

        return formatCourse(courseRepository.save(course));
    }

    @Transactional
    public void deleteCourse(UserEntity actor, UUID id) {
        CourseEntity course = courseRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");
        if (!"admin".equalsIgnoreCase(actor.getRole())
                && (course.getInstructor() == null || !course.getInstructor().getId().equals(actor.getId()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only delete courses assigned to you.");
        }
        courseRepository.delete(course);
    }

    // ================= Batches =================
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getBatchesForCourse(UserEntity actor, UUID courseId) {
        CourseEntity course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");
        return batchRepository.findByCourseIdOrderByCreatedAtDesc(courseId).stream()
                .map(this::formatBatch).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllBatches(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) {
            return List.of();
        }
        return batchRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode)
                .stream().map(this::formatBatch).collect(Collectors.toList());
    }

    @Transactional
    public Map<String, Object> createBatch(UserEntity actor, Map<String, Object> body) {
        String batchName = (String) body.get("batchName");
        if (batchName == null || batchName.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch name is required.");
        }

        UUID courseId;
        try {
            courseId = UUID.fromString(Objects.toString(body.get("courseId"), "").trim());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Course ID is required for a batch.");
        }

        CourseEntity course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");

        BatchEntity batch = new BatchEntity();
        batch.setBatchName(batchName.trim());
        batch.setCourse(course);
        batch.setStartDate(trimOrNull(body.get("startDate")));
        batch.setEndDate(trimOrNull(body.get("endDate")));
        batch.setInstituteCode(actor.getInstituteCode());

        return formatBatch(batchRepository.save(batch));
    }

    // ================= Enrollments =================
    @Transactional
    public Map<String, Object> enrollStudent(UserEntity actor, Map<String, Object> body) {
        UUID studentId = UUID.fromString(body.get("studentId").toString());
        UUID courseId = UUID.fromString(body.get("courseId").toString());
        UUID batchId = body.get("batchId") != null && !body.get("batchId").toString().isBlank()
                ? UUID.fromString(body.get("batchId").toString()) : null;

        UserEntity student = userRepository.findById(studentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found."));
        CourseEntity course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, student.getInstituteCode(), "Student not found.");
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");

        BatchEntity batch = null;
        if (batchId != null) {
            batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found."));
            requireSameInstitute(actor, batch.getInstituteCode(), "Batch not found.");
        }

        Optional<EnrollmentEntity> existing = enrollmentRepository.findByStudentIdAndCourseIdAndBatchId(studentId, courseId, batchId);
        if (existing.isPresent()) {
            return formatEnrollment(existing.get());
        }

        EnrollmentEntity enrollment = new EnrollmentEntity(student, course, batch);
        EnrollmentEntity saved = enrollmentRepository.save(enrollment);

        if (batch != null) {
            StudentProfileEntity profile = studentProfileRepository.findByUserId(studentId).orElseGet(() -> {
                StudentProfileEntity p = new StudentProfileEntity();
                p.setUser(student);
                p.setStudentId(student.getRollNumber() != null ? student.getRollNumber() : student.getUserId());
                return p;
            });
            profile.setBatch(batch);
            studentProfileRepository.save(profile);
        }

        return formatEnrollment(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getStudentEnrollments(UserEntity actor, UUID studentId) {
        if ("student".equalsIgnoreCase(actor.getRole()) && !actor.getId().equals(studentId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only view your own enrollments.");
        }
        UserEntity student = userRepository.findById(studentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found."));
        if (!actor.getId().equals(studentId)) {
            requireSameInstitute(actor, student.getInstituteCode(), "Student not found.");
        }
        return enrollmentRepository.findByStudentId(studentId).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getEnrolledStudentsForCourse(UserEntity actor, UUID courseId) {
        CourseEntity course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        requireSameInstitute(actor, course.getInstituteCode(), "Course not found.");
        return enrollmentRepository.findByCourseId(courseId).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getEnrolledStudentsForBatch(UserEntity actor, UUID batchId) {
        BatchEntity batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found."));
        requireSameInstitute(actor, batch.getInstituteCode(), "Batch not found.");
        return enrollmentRepository.findByBatchId(batchId).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    // ================= Formatters =================
    public Map<String, Object> formatCourse(CourseEntity c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", c.getId().toString());
        map.put("courseName", c.getCourseName());
        map.put("name", c.getCourseName());
        map.put("courseCode", c.getCourseCode());
        map.put("code", c.getCourseCode());
        map.put("description", c.getDescription());
        map.put("department", c.getDepartment());
        map.put("semester", c.getSemester());
        map.put("credits", c.getCredits());
        map.put("thumbnailUrl", c.getThumbnailUrl());
        map.put("instructorId", c.getInstructor() != null ? c.getInstructor().getId().toString() : null);
        map.put("instructorName", c.getInstructor() != null ? c.getInstructor().getName() : "Unassigned");
        map.put("instructor", c.getInstructor() != null ? c.getInstructor().getName() : "Unassigned");
        List<Map<String, Object>> syllabus = parseSyllabus(c.getSyllabusJson());
        map.put("syllabus", syllabus);
        long completedUnits = syllabus.stream().filter(u -> Boolean.TRUE.equals(u.get("completed"))).count();
        map.put("progress", syllabus.isEmpty() ? 0.0 : (double) completedUnits / syllabus.size());
        map.put("createdAt", c.getCreatedAt() != null ? c.getCreatedAt().toString() : null);
        long batchCount = batchRepository.findByCourseIdOrderByCreatedAtDesc(c.getId()).size();
        long enrollmentCount = enrollmentRepository.countByCourseId(c.getId());
        map.put("batchCount", batchCount);
        map.put("enrollmentCount", enrollmentCount);
        map.put("studentsEnrolled", enrollmentCount);
        return map;
    }

    public Map<String, Object> formatBatch(BatchEntity b) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", b.getId().toString());
        map.put("batchName", b.getBatchName());
        map.put("courseId", b.getCourse() != null ? b.getCourse().getId().toString() : null);
        map.put("courseName", b.getCourse() != null ? b.getCourse().getCourseName() : null);
        map.put("startDate", b.getStartDate());
        map.put("endDate", b.getEndDate());
        map.put("createdAt", b.getCreatedAt() != null ? b.getCreatedAt().toString() : null);
        long studentCount = enrollmentRepository.countByBatchId(b.getId());
        map.put("studentCount", studentCount);
        return map;
    }

    public Map<String, Object> formatEnrollment(EnrollmentEntity e) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", e.getId().toString());
        map.put("studentId", e.getStudent().getId().toString());
        map.put("studentName", e.getStudent().getName());
        map.put("studentEmail", e.getStudent().getEmail());
        map.put("courseId", e.getCourse().getId().toString());
        map.put("courseName", e.getCourse().getCourseName());
        map.put("courseCode", e.getCourse().getCourseCode());
        map.put("batchId", e.getBatch() != null ? e.getBatch().getId().toString() : null);
        map.put("batchName", e.getBatch() != null ? e.getBatch().getBatchName() : null);
        map.put("enrollmentDate", e.getEnrollmentDate() != null ? e.getEnrollmentDate().toString() : null);
        map.put("status", e.getStatus());
        return map;
    }

    private String serializeSyllabus(Object value) {
        if (value == null) return null;
        if (value instanceof String s) return s.isBlank() ? null : s;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid syllabus format.");
        }
    }

    private List<Map<String, Object>> parseSyllabus(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String trimOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
