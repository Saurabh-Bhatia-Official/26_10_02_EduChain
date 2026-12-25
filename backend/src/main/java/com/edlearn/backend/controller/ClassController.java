package com.edlearn.backend.controller;

import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.service.ClassService;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/classes")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class ClassController {

    private final ClassService classService;
    private final PortalAccessService accessService;

    public ClassController(ClassService classService, PortalAccessService accessService) {
        this.classService = classService;
        this.accessService = accessService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createClass(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        return classService.createClass(actor, body);
    }

    @GetMapping
    public List<Map<String, Object>> getClasses(
            HttpServletRequest request,
            @RequestParam(required = false) UUID instructorId,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) UUID batchId,
            @RequestParam(required = false) UUID courseId,
            @RequestParam(required = false) String semester) {
        UserEntity actor = accessService.require(request, "admin", "teacher", "instructor", "student", "institute");
        List<Map<String, Object>> list;
        if ("admin".equalsIgnoreCase(actor.getRole()) || "institute".equalsIgnoreCase(actor.getRole())) {
            list = classService.getAllClassesForAdmin(actor.getInstituteCode());
        } else if ("teacher".equalsIgnoreCase(actor.getRole()) || "instructor".equalsIgnoreCase(actor.getRole())) {
            list = classService.getInstructorClasses(actor.getId());
        } else {
            list = classService.getStudentClasses(actor);
        }

        return list.stream()
                .filter(c -> instructorId == null || instructorId.toString().equals(c.get("instructorId")))
                .filter(c -> subject == null || subject.isBlank() || String.valueOf(c.getOrDefault("subject", "")).toLowerCase().contains(subject.trim().toLowerCase()))
                .filter(c -> batchId == null || batchId.toString().equals(c.get("batchId")))
                .filter(c -> courseId == null || courseId.toString().equals(c.get("courseId")))
                .filter(c -> semester == null || semester.isBlank() || semester.trim().equalsIgnoreCase(String.valueOf(c.getOrDefault("semester", ""))))
                .collect(Collectors.toList());
    }

    @GetMapping("/upcoming")
    public List<Map<String, Object>> getUpcomingClasses(HttpServletRequest request) {
        List<Map<String, Object>> list = getClasses(request, null, null, null, null, null);
        return list.stream()
                .filter(c -> "Upcoming".equalsIgnoreCase((String) c.get("status")) || "Live".equalsIgnoreCase((String) c.get("status")))
                .collect(Collectors.toList());
    }

    @GetMapping("/history")
    public List<Map<String, Object>> getCompletedClasses(HttpServletRequest request) {
        List<Map<String, Object>> list = getClasses(request, null, null, null, null, null);
        return list.stream()
                .filter(c -> "Completed".equalsIgnoreCase((String) c.get("status")))
                .collect(Collectors.toList());
    }

    @PostMapping(value = "/generate-meet", consumes = {org.springframework.http.MediaType.APPLICATION_JSON_VALUE, org.springframework.http.MediaType.ALL_VALUE})
    public Map<String, Object> generateMeetLink(HttpServletRequest request, @RequestBody(required = false) Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        return classService.generateGoogleMeetLink(actor, body != null ? body : Map.of());
    }

    @PutMapping("/{id}")
    public Map<String, Object> updateClass(HttpServletRequest request, @PathVariable UUID id, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        return classService.updateClass(actor, id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteClass(HttpServletRequest request, @PathVariable UUID id) {
        UserEntity actor = accessService.require(request, "teacher", "instructor", "admin");
        classService.deleteClass(actor, id);
    }

    @PostMapping("/{id}/join")
    public Map<String, Object> joinClass(HttpServletRequest request, @PathVariable UUID id) {
        UserEntity actor = accessService.require(request, "student", "teacher", "instructor", "admin");
        return classService.joinClass(actor, id);
    }
}
