package com.edlearn.backend.controller;

import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.service.ClassroomService;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/public/classrooms")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class PublicClassroomController {

    private final ClassroomService classroomService;
    private final PortalAccessService accessService;

    public PublicClassroomController(ClassroomService classroomService, PortalAccessService accessService) {
        this.classroomService = classroomService;
        this.accessService = accessService;
    }

    @GetMapping
    public List<Map<String, Object>> searchPublicClassrooms(HttpServletRequest request, @RequestParam(required = false) String search) {
        UserEntity actor = accessService.resolveOptional(request).orElse(null);
        return classroomService.searchPublicClassrooms(actor, search);
    }
}
