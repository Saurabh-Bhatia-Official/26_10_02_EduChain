package com.edlearn.backend.controller;

import com.edlearn.backend.model.ClassEntity;
import com.edlearn.backend.model.CourseEntity;
import com.edlearn.backend.model.InstructorProfileEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.ClassRepository;
import com.edlearn.backend.repository.CourseRepository;
import com.edlearn.backend.repository.InstructorProfileRepository;
import com.edlearn.backend.repository.UserRepository;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/instructors")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class InstructorController {
    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder();

    private final UserRepository userRepository;
    private final InstructorProfileRepository instructorProfileRepository;
    private final CourseRepository courseRepository;
    private final ClassRepository classRepository;
    private final PortalAccessService accessService;

    public InstructorController(UserRepository userRepository,
                                InstructorProfileRepository instructorProfileRepository,
                                CourseRepository courseRepository,
                                ClassRepository classRepository,
                                PortalAccessService accessService) {
        this.userRepository = userRepository;
        this.instructorProfileRepository = instructorProfileRepository;
        this.courseRepository = courseRepository;
        this.classRepository = classRepository;
        this.accessService = accessService;
    }

    private UserEntity findInstructor(String id) {
        try {
            UUID uuid = UUID.fromString(id);
            Optional<UserEntity> byId = userRepository.findById(uuid);
            if (byId.isPresent() && isInstructorRole(byId.get().getRole())) {
                return byId.get();
            }
        } catch (Exception ignored) {}

        return userRepository.findByInstructorIdIgnoreCase(id)
                .or(() -> userRepository.findByUserId(id))
                .or(() -> userRepository.findByEmailIgnoreCase(id))
                .filter(u -> isInstructorRole(u.getRole()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found: " + id));
    }

    private boolean isInstructorRole(String role) {
        return "teacher".equalsIgnoreCase(role) || "instructor".equalsIgnoreCase(role);
    }

    private boolean sameInstitute(UserEntity a, UserEntity b) {
        return a.getInstituteCode() != null && !a.getInstituteCode().isBlank()
                && b.getInstituteCode() != null && !b.getInstituteCode().isBlank()
                && a.getInstituteCode().equalsIgnoreCase(b.getInstituteCode());
    }

    private void requireSameInstitute(UserEntity actor, UserEntity target) {
        if (!sameInstitute(actor, target)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found.");
        }
    }

    @GetMapping
    public List<UserEntity> getAllInstructors(HttpServletRequest request, @RequestParam(required = false) String search) {
        UserEntity actor = accessService.require(request, "admin", "teacher", "instructor", "institute");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            return List.of();
        }
        List<UserEntity> list = userRepository.findByInstituteCodeIgnoreCase(actor.getInstituteCode()).stream()
                .filter(u -> isInstructorRole(u.getRole()))
                .sorted(Comparator.comparing(UserEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        if (search != null && !search.isBlank()) {
            String q = search.toLowerCase();
            return list.stream()
                    .filter(i -> (i.getName() != null && i.getName().toLowerCase().contains(q)) ||
                                 (i.getEmail() != null && i.getEmail().toLowerCase().contains(q)) ||
                                 (i.getInstructorId() != null && i.getInstructorId().toLowerCase().contains(q)) ||
                                 (i.getDepartment() != null && i.getDepartment().toLowerCase().contains(q)) ||
                                 (i.getDesignation() != null && i.getDesignation().toLowerCase().contains(q)))
                    .toList();
        }
        return list;
    }

    @GetMapping("/workload")
    public Map<String, Object> getFacultyWorkload(HttpServletRequest request) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        String instCode = actor.getInstituteCode();
        if (instCode == null || instCode.isBlank()) {
            return Map.of(
                    "facultyCount", 0,
                    "totalTeachingMinutes", 0,
                    "totalTeachingHours", 0.0,
                    "totalCourseAssignments", 0,
                    "averageRating", null,
                    "hasRatings", false,
                    "faculty", List.of()
            );
        }

        List<UserEntity> instructors = userRepository.findByInstituteCodeIgnoreCase(instCode).stream()
                .filter(u -> isInstructorRole(u.getRole()))
                .sorted(Comparator.comparing(UserEntity::getName, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();

        List<CourseEntity> allCourses = courseRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode);
        List<ClassEntity> allClasses = classRepository.findAllByInstituteCode(instCode);

        List<Map<String, Object>> facultyRows = new ArrayList<>();
        int totalMinutes = 0;
        int totalAssignedCourses = 0;

        for (UserEntity ins : instructors) {
            List<CourseEntity> assigned = allCourses.stream()
                    .filter(c -> c.getInstructor() != null && ins.getId().equals(c.getInstructor().getId()))
                    .toList();
            List<ClassEntity> scheduled = allClasses.stream()
                    .filter(c -> c.getInstructor() != null && ins.getId().equals(c.getInstructor().getId()))
                    .toList();
            int minutes = scheduled.stream()
                    .mapToInt(c -> c.getDurationMinutes() != null && c.getDurationMinutes() > 0 ? c.getDurationMinutes() : 0)
                    .sum();
            totalMinutes += minutes;
            totalAssignedCourses += assigned.size();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", ins.getId().toString());
            row.put("instructorId", ins.getInstructorId() != null ? ins.getInstructorId() : "");
            row.put("name", ins.getName());
            row.put("email", ins.getEmail());
            row.put("department", ins.getDepartment() != null ? ins.getDepartment() : "");
            row.put("designation", ins.getDesignation() != null ? ins.getDesignation() : "");
            row.put("courseCount", assigned.size());
            row.put("courseNames", assigned.stream().map(CourseEntity::getCourseName).toList());
            row.put("scheduledLectures", scheduled.size());
            row.put("teachingMinutes", minutes);
            row.put("teachingHours", Math.round((minutes / 60.0) * 10.0) / 10.0);
            row.put("rating", null); // Genuine ratings not yet collected
            facultyRows.add(row);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("facultyCount", instructors.size());
        res.put("totalTeachingMinutes", totalMinutes);
        res.put("totalTeachingHours", Math.round((totalMinutes / 60.0) * 10.0) / 10.0);
        res.put("totalCourseAssignments", totalAssignedCourses);
        res.put("averageRating", null);
        res.put("hasRatings", false);
        res.put("faculty", facultyRows);
        return res;
    }

    @GetMapping("/me/profile")
    public Map<String, Object> getMyProfile(HttpServletRequest request) {
        UserEntity instructor = accessService.require(request, "teacher", "instructor");
        return buildProfileMap(instructor);
    }

    @PutMapping("/me/profile")
    public Map<String, Object> updateMyProfile(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        UserEntity instructor = accessService.require(request, "teacher", "instructor");

        if (body.containsKey("name")) {
            String name = Objects.toString(body.get("name"), "").trim();
            if (name.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name cannot be empty.");
            }
            instructor.setName(name);
        }
        if (body.containsKey("phone")) {
            instructor.setPhone(trimOrNull(body.get("phone")));
        }
        if (body.containsKey("department")) {
            instructor.setDepartment(trimOrNull(body.get("department")));
        }
        if (body.containsKey("designation")) {
            instructor.setDesignation(trimOrNull(body.get("designation")));
        }
        if (body.containsKey("qualification")) {
            instructor.setQualification(trimOrNull(body.get("qualification")));
        }
        if (body.containsKey("experience")) {
            instructor.setExperience(trimOrNull(body.get("experience")));
        }
        if (body.containsKey("address")) {
            instructor.setAddress(trimOrNull(body.get("address")));
        }
        if (body.containsKey("about") || body.containsKey("bio")) {
            Object val = body.containsKey("about") ? body.get("about") : body.get("bio");
            instructor.setAbout(trimOrNull(val));
        }

        UserEntity saved = userRepository.save(instructor);

        InstructorProfileEntity profile = instructorProfileRepository.findByUserId(saved.getId())
                .orElseGet(() -> {
                    InstructorProfileEntity p = new InstructorProfileEntity();
                    p.setUser(saved);
                    return p;
                });
        profile.setQualification(saved.getQualification());
        profile.setExpertise(saved.getDepartment());
        profile.setExperience(saved.getExperience());
        profile.setBio(saved.getAbout());
        instructorProfileRepository.save(profile);

        return buildProfileMap(saved);
    }

    @GetMapping("/{id}")
    public UserEntity getInstructor(HttpServletRequest request, @PathVariable String id) {
        UserEntity actor = accessService.require(request, "admin", "teacher", "instructor", "institute");
        UserEntity instructor = findInstructor(id);
        requireSameInstitute(actor, instructor);
        return instructor;
    }

    @GetMapping("/{id}/profile")
    public Map<String, Object> getInstructorProfile(HttpServletRequest request, @PathVariable String id) {
        UserEntity actor = accessService.require(request, "admin", "teacher", "instructor", "institute");
        UserEntity instructor = findInstructor(id);
        requireSameInstitute(actor, instructor);
        return buildProfileMap(instructor);
    }

    private Map<String, Object> buildProfileMap(UserEntity instructor) {
        Optional<InstructorProfileEntity> profileOpt = instructorProfileRepository.findByUserId(instructor.getId());
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", instructor.getId().toString());
        map.put("instructorId", instructor.getInstructorId());
        map.put("name", instructor.getName());
        map.put("email", instructor.getEmail());
        map.put("phone", instructor.getPhone());
        map.put("address", instructor.getAddress());
        map.put("department", instructor.getDepartment());
        map.put("designation", instructor.getDesignation());
        map.put("profileImage", instructor.getProfileImage());
        map.put("instituteCode", instructor.getInstituteCode());
        map.put("instituteName", instructor.getInstituteName());
        map.put("subject", instructor.getDepartment());
        map.put("expertise", profileOpt.map(InstructorProfileEntity::getExpertise).filter(v -> v != null && !v.isBlank()).orElse(instructor.getDepartment()));
        map.put("qualification", profileOpt.map(InstructorProfileEntity::getQualification).filter(v -> v != null && !v.isBlank()).orElse(instructor.getQualification()));
        map.put("experience", profileOpt.map(InstructorProfileEntity::getExperience).filter(v -> v != null && !v.isBlank()).orElse(instructor.getExperience()));
        map.put("bio", profileOpt.map(InstructorProfileEntity::getBio).filter(v -> v != null && !v.isBlank()).orElse(instructor.getAbout()));
        map.put("about", instructor.getAbout());
        map.put("joiningDate", instructor.getJoiningDate());
        map.put("status", instructor.getStatus());
        map.put("createdAt", instructor.getCreatedAt() != null ? instructor.getCreatedAt().toString() : null);
        return map;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserEntity createInstructor(HttpServletRequest request, @RequestBody UserEntity instructor) {
        UserEntity actor = accessService.require(request, "admin");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your admin account is not linked to an institute.");
        }

        if (instructor.getEmail() == null || instructor.getEmail().isBlank() || !instructor.getEmail().contains("@")
                || instructor.getName() == null || instructor.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Instructor name and a valid email are required.");
        }
        String initialPassword = instructor.getPassword();
        if (initialPassword == null || initialPassword.length() < 8
                || java.util.Set.of("password123", "edlearn123").contains(initialPassword)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Set a non-default initial password of at least 8 characters.");
        }
        String email = instructor.getEmail().trim();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already exists: " + email);
        }
        if (instructor.getInstructorId() != null && !instructor.getInstructorId().isBlank()) {
            if (userRepository.existsByInstructorIdIgnoreCase(instructor.getInstructorId().trim())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Instructor ID already exists: " + instructor.getInstructorId());
            }
        }

        instructor.setId(null);
        instructor.setRole("teacher");
        instructor.setEmail(email);
        instructor.setInstituteCode(actor.getInstituteCode());
        instructor.setInstituteName(actor.getInstituteName());
        instructor.setPassword(PASSWORD_ENCODER.encode(initialPassword));
        if (instructor.getUserId() == null || instructor.getUserId().isBlank()) {
            instructor.setUserId("ins_" + System.currentTimeMillis());
        }
        instructor.setName(instructor.getName().trim());
        if (instructor.getStatus() == null || instructor.getStatus().isBlank()) {
            instructor.setStatus("Active");
        }
        if (instructor.getInstructorId() == null || instructor.getInstructorId().isBlank()) {
            instructor.setInstructorId("INS-" + (1000 + new Random().nextInt(9000)));
        }

        // Preserve empty/null for optional fields instead of inventing dummy data
        instructor.setDepartment(trimOrNull(instructor.getDepartment()));
        instructor.setDesignation(trimOrNull(instructor.getDesignation()));
        instructor.setQualification(trimOrNull(instructor.getQualification()));
        instructor.setExperience(trimOrNull(instructor.getExperience()));
        instructor.setPhone(trimOrNull(instructor.getPhone()));
        instructor.setAddress(trimOrNull(instructor.getAddress()));
        instructor.setJoiningDate(trimOrNull(instructor.getJoiningDate()));
        instructor.setAbout(trimOrNull(instructor.getAbout()));

        try {
            UserEntity savedInstructor = userRepository.save(instructor);

            InstructorProfileEntity profile = new InstructorProfileEntity();
            profile.setUser(savedInstructor);
            profile.setQualification(savedInstructor.getQualification());
            profile.setExpertise(savedInstructor.getDepartment());
            profile.setExperience(savedInstructor.getExperience());
            profile.setBio(savedInstructor.getAbout());
            instructorProfileRepository.save(profile);

            return savedInstructor;
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.", ex);
        }
    }

    @PutMapping("/{id}")
    public UserEntity updateInstructor(HttpServletRequest request, @PathVariable String id, @RequestBody UserEntity updated) {
        UserEntity actor = accessService.require(request, "admin");
        UserEntity instructor = findInstructor(id);
        requireSameInstitute(actor, instructor);

        if (updated.getName() != null && !updated.getName().isBlank()) {
            instructor.setName(updated.getName().trim());
        } else if (updated.getFullName() != null && !updated.getFullName().isBlank()) {
            instructor.setName(updated.getFullName().trim());
        }
        if (updated.getEmail() != null && !updated.getEmail().isBlank()) instructor.setEmail(updated.getEmail().trim());
        if (updated.getInstructorId() != null && !updated.getInstructorId().isBlank()) instructor.setInstructorId(updated.getInstructorId().trim());
        if (updated.getDepartment() != null) instructor.setDepartment(trimOrNull(updated.getDepartment()));
        if (updated.getDesignation() != null) instructor.setDesignation(trimOrNull(updated.getDesignation()));
        if (updated.getQualification() != null) instructor.setQualification(trimOrNull(updated.getQualification()));
        if (updated.getExperience() != null) instructor.setExperience(trimOrNull(updated.getExperience()));
        if (updated.getPhone() != null) instructor.setPhone(trimOrNull(updated.getPhone()));
        if (updated.getAddress() != null) instructor.setAddress(trimOrNull(updated.getAddress()));
        if (updated.getProfileImage() != null && !updated.getProfileImage().isBlank()) instructor.setProfileImage(updated.getProfileImage().trim());
        if (updated.getAbout() != null) instructor.setAbout(trimOrNull(updated.getAbout()));
        if (updated.getStatus() != null && !updated.getStatus().isBlank()) instructor.setStatus(updated.getStatus().trim());
        if (updated.getPassword() != null && !updated.getPassword().isBlank()) {
            if (updated.getPassword().length() < 8) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must contain at least 8 characters.");
            instructor.setPassword(PASSWORD_ENCODER.encode(updated.getPassword()));
        }

        UserEntity saved = userRepository.save(instructor);

        try {
            InstructorProfileEntity profile = instructorProfileRepository.findByUserId(saved.getId())
                    .orElseGet(() -> {
                        InstructorProfileEntity p = new InstructorProfileEntity();
                        p.setUser(saved);
                        return p;
                    });
            profile.setQualification(saved.getQualification());
            profile.setExpertise(saved.getDepartment());
            profile.setExperience(saved.getExperience());
            profile.setBio(saved.getAbout());
            instructorProfileRepository.save(profile);
        } catch (Exception ignored) {}

        return saved;
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<Map<String, Object>> updateStatus(HttpServletRequest request, @PathVariable String id, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "admin");
        UserEntity instructor = findInstructor(id);
        requireSameInstitute(actor, instructor);
        String status = (String) body.get("status");
        if (status != null && !status.isBlank()) {
            instructor.setStatus(status.trim());
            userRepository.save(instructor);
        }
        return ResponseEntity.ok(Map.of("success", true, "id", id, "status", instructor.getStatus()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> deleteInstructor(HttpServletRequest request, @PathVariable String id) {
        UserEntity actor = accessService.require(request, "admin");
        UserEntity instructor = findInstructor(id);
        requireSameInstitute(actor, instructor);
        try {
            instructorProfileRepository.deleteByUserId(instructor.getId());
        } catch (Exception ignored) {}
        userRepository.delete(instructor);
        return ResponseEntity.ok(Map.of("success", true, "message", "Instructor deleted successfully", "id", id));
    }

    private String trimOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
