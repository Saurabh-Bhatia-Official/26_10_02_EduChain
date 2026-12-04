package com.edlearn.backend.service;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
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

    // ================= Courses =================
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllCourses(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) return Collections.emptyList();
        List<CourseEntity> list = courseRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);
        return list.stream().map(this::formatCourse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCourseById(UUID id, String instituteCode) {
        CourseEntity course = courseRepository.findByIdAndInstituteCodeIgnoreCase(id, instituteCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        return formatCourse(course);
    }

    @Transactional
    public Map<String, Object> createCourse(UserEntity actor, Map<String, Object> body) {
        requireInstitute(actor.getInstituteCode());
        String name = (String) body.get("courseName");
        if (name == null || name.trim().isEmpty()) {
            name = (String) body.get("name");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Course name is required.");
        }

        CourseEntity course = new CourseEntity();
        course.setCourseName(name.trim());
        course.setCourseCode((String) body.get("courseCode"));
        if (course.getCourseCode() == null || course.getCourseCode().isBlank()) {
            course.setCourseCode("CRS-" + (100 + new Random().nextInt(900)));
        }
        course.setDescription((String) body.get("description"));
        course.setThumbnailUrl((String) body.get("thumbnailUrl"));
        course.setInstituteCode(actor.getInstituteCode());

        // Assign instructor if given or if actor is instructor
        if (body.get("instructorId") != null) {
            String insIdStr = body.get("instructorId").toString();
            try {
                UserEntity instructor = userRepository.findById(UUID.fromString(insIdStr))
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found."));
                if (!isSameInstitute(actor.getInstituteCode(), instructor.getInstituteCode())) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found.");
                }
                course.setInstructor(instructor);
            } catch (IllegalArgumentException ignored) {}
        } else if ("instructor".equalsIgnoreCase(actor.getRole()) || "teacher".equalsIgnoreCase(actor.getRole())) {
            course.setInstructor(actor);
        }

        CourseEntity saved = courseRepository.save(course);

        // Auto-create default batch if requested
        String defaultBatchName = (String) body.get("defaultBatchName");
        if (defaultBatchName != null && !defaultBatchName.isBlank()) {
            BatchEntity batch = new BatchEntity(defaultBatchName.trim(), saved);
            batch.setInstituteCode(actor.getInstituteCode());
            batchRepository.save(batch);
        }

        return formatCourse(saved);
    }

    @Transactional
    public Map<String, Object> updateCourse(UUID id, String instituteCode, Map<String, Object> body) {
        CourseEntity course = courseRepository.findByIdAndInstituteCodeIgnoreCase(id, instituteCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));

        if (body.get("courseName") != null) course.setCourseName(body.get("courseName").toString().trim());
        if (body.get("courseCode") != null) course.setCourseCode(body.get("courseCode").toString().trim());
        if (body.get("description") != null) course.setDescription(body.get("description").toString());
        if (body.get("thumbnailUrl") != null) course.setThumbnailUrl(body.get("thumbnailUrl").toString());
        course.setUpdatedAt(LocalDateTime.now());

        if (body.get("instructorId") != null) {
            try {
                UserEntity instructor = userRepository.findById(UUID.fromString(body.get("instructorId").toString()))
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found."));
                if (!isSameInstitute(instituteCode, instructor.getInstituteCode())) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found.");
                }
                course.setInstructor(instructor);
            } catch (IllegalArgumentException ignored) {}
        }

        return formatCourse(courseRepository.save(course));
    }

    @Transactional
    public void deleteCourse(UUID id, String instituteCode) {
        CourseEntity course = courseRepository.findByIdAndInstituteCodeIgnoreCase(id, instituteCode)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        courseRepository.delete(course);
    }

    // ================= Batches =================
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getBatchesForCourse(UUID courseId, String instituteCode) {
        if (courseRepository.findByIdAndInstituteCodeIgnoreCase(courseId, instituteCode).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found.");
        }
        return batchRepository.findByCourseIdAndInstituteCodeIgnoreCaseOrderByCreatedAtDesc(courseId, instituteCode).stream()
                .map(this::formatBatch).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllBatches(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) return Collections.emptyList();
        List<BatchEntity> list = batchRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);
        return list.stream().map(this::formatBatch).collect(Collectors.toList());
    }

    @Transactional
    public Map<String, Object> createBatch(UserEntity actor, Map<String, Object> body) {
        requireInstitute(actor.getInstituteCode());
        String batchName = (String) body.get("batchName");
        if (batchName == null || batchName.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch name is required.");
        }

        UUID courseId = null;
        if (body.get("courseId") != null) {
            try {
                courseId = UUID.fromString(body.get("courseId").toString());
            } catch (Exception ignored) {}
        }

        if (courseId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Course ID is required for a batch.");
        }

        CourseEntity course = courseRepository.findByIdAndInstituteCodeIgnoreCase(courseId, actor.getInstituteCode())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));

        BatchEntity batch = new BatchEntity();
        batch.setBatchName(batchName.trim());
        batch.setCourse(course);
        batch.setStartDate((String) body.get("startDate"));
        batch.setEndDate((String) body.get("endDate"));
        batch.setInstituteCode(actor.getInstituteCode());

        return formatBatch(batchRepository.save(batch));
    }

    // ================= Enrollments =================
    @Transactional
    public Map<String, Object> enrollStudent(UserEntity actor, Map<String, Object> body) {
        UUID studentId = UUID.fromString(body.get("studentId").toString());
        UUID courseId = UUID.fromString(body.get("courseId").toString());
        UUID batchId = body.get("batchId") != null ? UUID.fromString(body.get("batchId").toString()) : null;

        requireInstitute(actor.getInstituteCode());
        UserEntity student = userRepository.findById(studentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found."));
        CourseEntity course = courseRepository.findByIdAndInstituteCodeIgnoreCase(courseId, actor.getInstituteCode())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
        if (!"student".equalsIgnoreCase(student.getRole()) || !isSameInstitute(actor.getInstituteCode(), student.getInstituteCode())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Student not found.");
        }
        BatchEntity batch = batchId != null ? batchRepository.findByIdAndInstituteCodeIgnoreCase(batchId, actor.getInstituteCode())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found.")) : null;
        if (batch != null && (batch.getCourse() == null || !batch.getCourse().getId().equals(courseId))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Batch must belong to the selected course.");
        }

        Optional<EnrollmentEntity> existing = enrollmentRepository.findByStudentIdAndCourseIdAndBatchId(studentId, courseId, batchId);
        if (existing.isPresent()) {
            return formatEnrollment(existing.get());
        }

        EnrollmentEntity enrollment = new EnrollmentEntity(student, course, batch);
        EnrollmentEntity saved = enrollmentRepository.save(enrollment);

        // Update student profile batch if not set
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
    public List<Map<String, Object>> getStudentEnrollments(UUID studentId, String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) return Collections.emptyList();
        return enrollmentRepository.findByStudentIdAndInstituteCode(studentId, instituteCode).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getEnrolledStudentsForCourse(UUID courseId, String instituteCode) {
        if (courseRepository.findByIdAndInstituteCodeIgnoreCase(courseId, instituteCode).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found.");
        }
        return enrollmentRepository.findByCourseIdAndInstituteCode(courseId, instituteCode).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getEnrolledStudentsForBatch(UUID batchId, String instituteCode) {
        if (batchRepository.findByIdAndInstituteCodeIgnoreCase(batchId, instituteCode).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found.");
        }
        return enrollmentRepository.findByBatchIdAndInstituteCode(batchId, instituteCode).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllEnrollments(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) return Collections.emptyList();
        return enrollmentRepository.findAllByInstituteCode(instituteCode).stream()
                .map(this::formatEnrollment).collect(Collectors.toList());
    }

    // ================= Formatters =================
    public Map<String, Object> formatCourse(CourseEntity c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", c.getId().toString());
        map.put("courseName", c.getCourseName());
        map.put("courseCode", c.getCourseCode());
        map.put("description", c.getDescription());
        map.put("thumbnailUrl", c.getThumbnailUrl());
        map.put("instructorId", c.getInstructor() != null ? c.getInstructor().getId().toString() : null);
        map.put("instructorName", c.getInstructor() != null ? c.getInstructor().getName() : "Unassigned");
        map.put("createdAt", c.getCreatedAt() != null ? c.getCreatedAt().toString() : null);
        long batchCount = batchRepository.findByCourseIdAndInstituteCodeIgnoreCaseOrderByCreatedAtDesc(c.getId(), c.getInstituteCode()).size();
        long enrollmentCount = enrollmentRepository.countByCourseIdAndInstituteCode(c.getId(), c.getInstituteCode());
        map.put("batchCount", batchCount);
        map.put("enrollmentCount", enrollmentCount);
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
        long studentCount = enrollmentRepository.countByBatchIdAndInstituteCode(b.getId(), b.getInstituteCode());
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
        map.put("batchId", e.getBatch() != null ? e.getBatch().getId().toString() : null);
        map.put("batchName", e.getBatch() != null ? e.getBatch().getBatchName() : "General");
        map.put("enrollmentDate", e.getEnrollmentDate() != null ? e.getEnrollmentDate().toString() : null);
        map.put("status", e.getStatus());
        return map;
    }

    private void requireInstitute(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
    }

    private boolean isSameInstitute(String first, String second) {
        return first != null && second != null && first.equalsIgnoreCase(second);
    }
}
