package com.edlearn.backend.controller;

import com.edlearn.backend.model.AcademicPlanEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.AcademicPlanRepository;
import com.edlearn.backend.service.PortalAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/academic-plans")
@CrossOrigin(originPatterns = "*", allowedHeaders = "*")
public class AcademicPlanController {

    private final AcademicPlanRepository repository;
    private final PortalAccessService accessService;

    public AcademicPlanController(AcademicPlanRepository repository, PortalAccessService accessService) {
        this.repository = repository;
        this.accessService = accessService;
    }

    @GetMapping
    public List<Map<String, Object>> listPlans(HttpServletRequest request,
                                               @RequestParam(required = false) String academicYear) {
        UserEntity actor = accessService.require(request, "admin", "institute", "teacher", "instructor", "student");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) return List.of();
        List<AcademicPlanEntity> list = (academicYear != null && !academicYear.isBlank())
                ? repository.findByInstituteCodeIgnoreCaseAndAcademicYearIgnoreCaseOrderByStartDateAsc(actor.getInstituteCode(), academicYear.trim())
                : repository.findByInstituteCodeIgnoreCaseOrderByStartDateAsc(actor.getInstituteCode());
        return list.stream().map(this::format).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createPlan(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        String title = Objects.toString(body.get("title"), "").trim();
        String academicYear = Objects.toString(body.get("academicYear"), "").trim();
        String startDateStr = Objects.toString(body.get("startDate"), "").trim();
        if (title.isEmpty() || academicYear.isEmpty() || startDateStr.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Title, academic year, and start date are required.");
        }
        LocalDate startDate = parseDate(startDateStr, "startDate");
        LocalDate endDate = null;
        if (body.get("endDate") != null && !body.get("endDate").toString().isBlank()) {
            endDate = parseDate(body.get("endDate").toString(), "endDate");
            if (endDate.isBefore(startDate)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End date cannot be before start date.");
            }
        }

        AcademicPlanEntity plan = new AcademicPlanEntity();
        plan.setInstituteCode(actor.getInstituteCode());
        plan.setTitle(title);
        plan.setAcademicYear(academicYear);
        plan.setSemester(trimOrNull(body.get("semester")));
        plan.setDescription(trimOrNull(body.get("description")));
        plan.setStartDate(startDate);
        plan.setEndDate(endDate);
        String type = trimOrNull(body.get("milestoneType"));
        plan.setMilestoneType(type != null ? type.toUpperCase(Locale.ROOT) : "MILESTONE");
        plan.setCreatedBy(actor);
        plan.setCreatedAt(LocalDateTime.now());
        plan.setUpdatedAt(LocalDateTime.now());
        return format(repository.save(plan));
    }

    @PutMapping("/{id}")
    public Map<String, Object> updatePlan(HttpServletRequest request, @PathVariable UUID id, @RequestBody Map<String, Object> body) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        AcademicPlanEntity plan = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academic plan not found."));
        requireSameInstitute(actor, plan);

        if (body.containsKey("title")) {
            String t = Objects.toString(body.get("title"), "").trim();
            if (t.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Title cannot be empty.");
            plan.setTitle(t);
        }
        if (body.containsKey("academicYear")) {
            String y = Objects.toString(body.get("academicYear"), "").trim();
            if (y.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Academic year cannot be empty.");
            plan.setAcademicYear(y);
        }
        if (body.containsKey("semester")) plan.setSemester(trimOrNull(body.get("semester")));
        if (body.containsKey("description")) plan.setDescription(trimOrNull(body.get("description")));
        if (body.containsKey("startDate") && body.get("startDate") != null && !body.get("startDate").toString().isBlank()) {
            plan.setStartDate(parseDate(body.get("startDate").toString(), "startDate"));
        }
        if (body.containsKey("endDate")) {
            String e = Objects.toString(body.get("endDate"), "").trim();
            plan.setEndDate(e.isEmpty() ? null : parseDate(e, "endDate"));
        }
        if (plan.getEndDate() != null && plan.getEndDate().isBefore(plan.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End date cannot be before start date.");
        }
        if (body.containsKey("milestoneType")) {
            String type = trimOrNull(body.get("milestoneType"));
            if (type != null) plan.setMilestoneType(type.toUpperCase(Locale.ROOT));
        }
        plan.setUpdatedAt(LocalDateTime.now());
        return format(repository.save(plan));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePlan(HttpServletRequest request, @PathVariable UUID id) {
        UserEntity actor = accessService.require(request, "admin", "institute");
        AcademicPlanEntity plan = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Academic plan not found."));
        requireSameInstitute(actor, plan);
        repository.delete(plan);
    }

    private void requireSameInstitute(UserEntity actor, AcademicPlanEntity plan) {
        if (actor.getInstituteCode() == null || !actor.getInstituteCode().equalsIgnoreCase(plan.getInstituteCode())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Academic plan not found.");
        }
    }

    private LocalDate parseDate(String raw, String field) {
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be in YYYY-MM-DD format.");
        }
    }

    private String trimOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private Map<String, Object> format(AcademicPlanEntity p) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", p.getId().toString());
        map.put("academicYear", p.getAcademicYear());
        map.put("semester", p.getSemester());
        map.put("title", p.getTitle());
        map.put("description", p.getDescription());
        map.put("startDate", p.getStartDate() != null ? p.getStartDate().toString() : null);
        map.put("endDate", p.getEndDate() != null ? p.getEndDate().toString() : null);
        map.put("milestoneType", p.getMilestoneType());
        map.put("createdByName", p.getCreatedBy() != null ? p.getCreatedBy().getName() : null);
        map.put("createdAt", p.getCreatedAt() != null ? p.getCreatedAt().toString() : null);
        return map;
    }
}
