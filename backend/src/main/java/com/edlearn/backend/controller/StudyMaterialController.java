package com.edlearn.backend.controller;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
import com.edlearn.backend.service.CloudinaryService;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/materials")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class StudyMaterialController {

    private static final long MAX_UPLOAD_BYTES = 25L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "png", "jpg", "jpeg", "zip");

    private final StudyMaterialRepository materialRepository;
    private final CourseRepository courseRepository;
    private final BatchRepository batchRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassroomMemberRepository memberRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final CloudinaryService cloudinaryService;
    private final PortalAccessService accessService;

    public StudyMaterialController(StudyMaterialRepository materialRepository,
                                   CourseRepository courseRepository,
                                   BatchRepository batchRepository,
                                   ClassroomRepository classroomRepository,
                                   ClassroomMemberRepository memberRepository,
                                   EnrollmentRepository enrollmentRepository,
                                   CloudinaryService cloudinaryService,
                                   PortalAccessService accessService) {
        this.materialRepository = materialRepository;
        this.courseRepository = courseRepository;
        this.batchRepository = batchRepository;
        this.classroomRepository = classroomRepository;
        this.memberRepository = memberRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.cloudinaryService = cloudinaryService;
        this.accessService = accessService;
    }

    @GetMapping
    public List<Map<String, Object>> listMaterials(HttpServletRequest request,
                                                   @RequestParam(required = false) UUID courseId) {
        UserEntity actor = accessService.require(request, "admin", "institute", "teacher", "instructor", "student");
        String instCode = actor.getInstituteCode();
        if (instCode == null || instCode.isBlank()) return List.of();

        List<StudyMaterialEntity> materials;
        String role = actor.getRole().toLowerCase(Locale.ROOT);
        if ("admin".equals(role) || "institute".equals(role)) {
            materials = materialRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode);
        } else if ("teacher".equals(role) || "instructor".equals(role)) {
            materials = materialRepository.findByUploadedByIdOrderByCreatedAtDesc(actor.getId());
        } else {
            // Students ONLY see materials for their enrolled courses, batches, or active classrooms within their institute
            List<EnrollmentEntity> enrollments = enrollmentRepository.findByStudentId(actor.getId());
            Set<UUID> courseIds = new HashSet<>();
            Set<UUID> batchIds = new HashSet<>();
            for (EnrollmentEntity e : enrollments) {
                if (e.getCourse() != null) courseIds.add(e.getCourse().getId());
                if (e.getBatch() != null) batchIds.add(e.getBatch().getId());
            }
            Set<UUID> classroomIds = new HashSet<>();
            for (ClassroomMemberEntity m : memberRepository.findByUserIdAndStatus(actor.getId(), "ACTIVE")) {
                if (m.getClassroom() != null) classroomIds.add(m.getClassroom().getId());
            }

            Map<UUID, StudyMaterialEntity> visible = new LinkedHashMap<>();
            if (!courseIds.isEmpty()) {
                materialRepository.findByCourseIdInOrderByCreatedAtDesc(new ArrayList<>(courseIds))
                        .stream().filter(m -> instCode.equalsIgnoreCase(m.getInstituteCode()))
                        .forEach(m -> visible.put(m.getId(), m));
            }
            if (!batchIds.isEmpty()) {
                materialRepository.findByBatchIdInOrderByCreatedAtDesc(new ArrayList<>(batchIds))
                        .stream().filter(m -> instCode.equalsIgnoreCase(m.getInstituteCode()))
                        .forEach(m -> visible.put(m.getId(), m));
            }
            if (!classroomIds.isEmpty()) {
                materialRepository.findByClassroomIdInOrderByCreatedAtDesc(new ArrayList<>(classroomIds))
                        .stream().filter(m -> instCode.equalsIgnoreCase(m.getInstituteCode()))
                        .forEach(m -> visible.put(m.getId(), m));
            }
            materials = new ArrayList<>(visible.values());
            materials.sort(Comparator.comparing(StudyMaterialEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        }

        if (courseId != null) {
            materials = materials.stream()
                    .filter(m -> m.getCourse() != null && courseId.equals(m.getCourse().getId()))
                    .toList();
        }
        return materials.stream().map(this::format).toList();
    }

    @PostMapping("/upload")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> uploadMaterial(
            HttpServletRequest request,
            @RequestParam("file") MultipartFile file,
            @RequestParam("title") String title,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) UUID courseId,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID classroomId) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        if (title == null || title.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Material title is required.");
        }
        if (file == null || file.isEmpty() || file.getSize() > MAX_UPLOAD_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload a non-empty file up to 25 MB.");
        }
        String original = Objects.toString(file.getOriginalFilename(), "");
        String ext = original.contains(".") ? original.substring(original.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file type.");
        }

        StudyMaterialEntity material = new StudyMaterialEntity();
        material.setInstituteCode(actor.getInstituteCode());
        material.setTitle(title.trim());
        material.setDescription(description != null && !description.isBlank() ? description.trim() : null);
        attachRelations(actor, material, courseId, batchId, classroomId);

        try {
            StoredFileEntity stored = cloudinaryService.uploadFile(file, "educhain/materials/" + actor.getInstituteCode(), actor.getId().toString());
            material.setFileName(stored.getFileName());
            material.setFileUrl(stored.getFileUrl());
            material.setFileType(stored.getContentType());
            material.setFileSize(stored.getFileSize());
            material.setFileKey(stored.getFileKey());
        } catch (IOException | RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "File storage upload failed: " + ex.getMessage());
        }

        material.setUploadedBy(actor);
        material.setCreatedAt(LocalDateTime.now());
        return format(materialRepository.save(material));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createMaterialLink(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        String title = Objects.toString(body.get("title"), "").trim();
        String fileUrl = Objects.toString(body.get("fileUrl"), "").trim();
        if (title.isEmpty() || fileUrl.isEmpty() || !fileUrl.startsWith("https://")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Title and a valid HTTPS file URL are required.");
        }

        StudyMaterialEntity material = new StudyMaterialEntity();
        material.setInstituteCode(actor.getInstituteCode());
        material.setTitle(title);
        material.setDescription(body.get("description") != null ? body.get("description").toString().trim() : null);
        material.setFileName(body.get("fileName") != null ? body.get("fileName").toString().trim() : title);
        material.setFileUrl(fileUrl);
        material.setFileType(body.get("fileType") != null ? body.get("fileType").toString().trim() : null);
        if (body.get("fileSize") instanceof Number n) material.setFileSize(n.longValue());

        UUID courseId = parseUuid(body.get("courseId"));
        UUID batchId = parseUuid(body.get("batchId"));
        UUID classroomId = parseUuid(body.get("classroomId"));
        attachRelations(actor, material, courseId, batchId, classroomId);

        material.setUploadedBy(actor);
        material.setCreatedAt(LocalDateTime.now());
        return format(materialRepository.save(material));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMaterial(HttpServletRequest request, @PathVariable UUID id) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        StudyMaterialEntity m = materialRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Study material not found."));
        if (actor.getInstituteCode() == null || !actor.getInstituteCode().equalsIgnoreCase(m.getInstituteCode())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Study material not found.");
        }
        if (!"admin".equalsIgnoreCase(actor.getRole()) && !m.getUploadedBy().getId().equals(actor.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only delete materials you uploaded.");
        }
        materialRepository.delete(m);
    }

    private void attachRelations(UserEntity actor, StudyMaterialEntity material, UUID courseId, UUID batchId, UUID classroomId) {
        if (courseId != null) {
            CourseEntity course = courseRepository.findById(courseId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(course.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found.");
            }
            material.setCourse(course);
        }
        if (batchId != null) {
            BatchEntity batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(batch.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found.");
            }
            material.setBatch(batch);
        }
        if (classroomId != null) {
            ClassroomEntity classroom = classroomRepository.findById(classroomId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Classroom not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(classroom.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Classroom not found.");
            }
            material.setClassroom(classroom);
        }
    }

    private UUID parseUuid(Object raw) {
        if (raw == null || raw.toString().isBlank()) return null;
        return UUID.fromString(raw.toString().trim());
    }

    private Map<String, Object> format(StudyMaterialEntity m) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", m.getId().toString());
        map.put("title", m.getTitle());
        map.put("description", m.getDescription());
        map.put("fileName", m.getFileName());
        map.put("fileUrl", m.getFileUrl());
        map.put("fileType", m.getFileType());
        map.put("fileSize", m.getFileSize());
        map.put("courseId", m.getCourse() != null ? m.getCourse().getId().toString() : null);
        map.put("courseName", m.getCourse() != null ? m.getCourse().getCourseName() : null);
        map.put("batchId", m.getBatch() != null ? m.getBatch().getId().toString() : null);
        map.put("batchName", m.getBatch() != null ? m.getBatch().getBatchName() : null);
        map.put("classroomId", m.getClassroom() != null ? m.getClassroom().getId().toString() : null);
        map.put("classroomName", m.getClassroom() != null ? m.getClassroom().getName() : null);
        map.put("uploadedById", m.getUploadedBy() != null ? m.getUploadedBy().getId().toString() : null);
        map.put("uploadedByName", m.getUploadedBy() != null ? m.getUploadedBy().getName() : null);
        map.put("createdAt", m.getCreatedAt() != null ? m.getCreatedAt().toString() : null);
        return map;
    }
}
