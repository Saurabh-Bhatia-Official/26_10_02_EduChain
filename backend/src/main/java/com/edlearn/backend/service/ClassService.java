package com.edlearn.backend.service;

import com.edlearn.backend.model.*;
import com.edlearn.backend.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ClassService {

    private final ClassRepository classRepository;
    private final CourseRepository courseRepository;
    private final BatchRepository batchRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final UserOAuthTokenRepository oauthTokenRepository;

    public ClassService(ClassRepository classRepository,
                        CourseRepository courseRepository,
                        BatchRepository batchRepository,
                        EnrollmentRepository enrollmentRepository,
                        UserRepository userRepository,
                        UserOAuthTokenRepository oauthTokenRepository) {
        this.classRepository = classRepository;
        this.courseRepository = courseRepository;
        this.batchRepository = batchRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.oauthTokenRepository = oauthTokenRepository;
    }

    /**
     * Real Google Meet automatic creation requires Google Calendar OAuth credentials and API integration.
     * We do NOT fabricate random meeting links.
     */
    public Map<String, Object> generateGoogleMeetLink(UserEntity instructor, Map<String, Object> details) {
        Optional<UserOAuthTokenEntity> oauthOpt = oauthTokenRepository.findByUserId(instructor.getId());
        if (oauthOpt.isEmpty() || oauthOpt.get().getAccessToken() == null || oauthOpt.get().getAccessToken().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Google Meet API integration is not configured (missing Google OAuth / Calendar API credentials). Please paste a real Google Meet URL created in Google Meet or Google Calendar."
            );
        }
        throw new ResponseStatusException(
                HttpStatus.NOT_IMPLEMENTED,
                "Google Calendar API client is not configured in this backend. Please paste a real Google Meet URL created in Google Meet or Google Calendar."
        );
    }

    public String validateAndNormalizeMeetUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google Meet URL is required.");
        }
        String trimmed = url.trim();
        try {
            URI uri = URI.create(trimmed);
            if (!"https".equalsIgnoreCase(uri.getScheme()) ||
                uri.getHost() == null ||
                !"meet.google.com".equalsIgnoreCase(uri.getHost()) ||
                uri.getPort() != -1 ||
                uri.getRawUserInfo() != null ||
                uri.getPath() == null ||
                uri.getPath().length() <= 1) {
                throw new IllegalArgumentException();
            }
            return uri.toString();
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please provide a valid Google Meet URL (e.g. https://meet.google.com/abc-defg-hij).");
        }
    }

    private void requireSameInstitute(UserEntity actor, ClassEntity cls) {
        String clsInst = cls.getInstituteCode();
        if (clsInst == null || clsInst.isBlank()) {
            clsInst = cls.getInstructor() != null ? cls.getInstructor().getInstituteCode() : null;
        }
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()
                || clsInst == null || clsInst.isBlank()
                || !actor.getInstituteCode().equalsIgnoreCase(clsInst)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Class not found.");
        }
    }

    @Transactional
    public Map<String, Object> createClass(UserEntity actor, Map<String, Object> body) {
        if (actor.getInstituteCode() == null || actor.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        String title = Objects.toString(body.get("title"), "").trim();
        if (title.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Class title is required.");
        }

        String classDate = Objects.toString(body.get("classDate"), "").trim();
        if (classDate.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Class date is required.");
        }

        String startTime = Objects.toString(body.get("startTime"), "").trim();
        String endTime = Objects.toString(body.get("endTime"), "").trim();
        if (startTime.isEmpty() || endTime.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start time and end time are required.");
        }
        validateTimeRange(startTime, endTime);

        String googleMeetUrl = body.get("googleMeetUrl") != null ? body.get("googleMeetUrl").toString().trim()
                : (body.get("meetLink") != null ? body.get("meetLink").toString().trim() : "");

        if (!googleMeetUrl.isEmpty()) {
            googleMeetUrl = validateAndNormalizeMeetUrl(googleMeetUrl);
        } else {
            googleMeetUrl = null;
        }

        UserEntity instructor = actor;
        if ("admin".equalsIgnoreCase(actor.getRole()) && body.get("instructorId") != null && !body.get("instructorId").toString().isBlank()) {
            UUID insId = UUID.fromString(body.get("instructorId").toString().trim());
            UserEntity candidate = userRepository.findById(insId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Instructor not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(candidate.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Instructor does not belong to your institute.");
            }
            instructor = candidate;
        }

        ClassEntity cls = new ClassEntity();
        cls.setInstructor(instructor);
        cls.setInstituteCode(actor.getInstituteCode());
        cls.setTitle(title);
        cls.setSubject(trimOrNull(body.get("subject")));
        cls.setDescription(trimOrNull(body.get("description")));
        cls.setTopic(trimOrNull(body.get("topic")));
        cls.setRoom(trimOrNull(body.get("room")));
        cls.setSemester(trimOrNull(body.get("semester")));
        String sessionType = trimOrNull(body.get("sessionType"));
        cls.setSessionType(sessionType != null ? sessionType.toUpperCase(Locale.ROOT) : "LECTURE");
        cls.setClassDate(classDate);
        cls.setStartTime(startTime);
        cls.setEndTime(endTime);
        cls.setGoogleMeetUrl(googleMeetUrl);
        cls.setThumbnailUrl(trimOrNull(body.get("thumbnailUrl")));
        cls.setStatus("Upcoming");

        if (body.get("durationMinutes") instanceof Number n && n.intValue() > 0) {
            cls.setDurationMinutes(n.intValue());
        } else {
            cls.setDurationMinutes(calculateDurationMinutes(startTime, endTime));
        }

        if (body.get("courseId") != null && !body.get("courseId").toString().isBlank()) {
            UUID courseId = UUID.fromString(body.get("courseId").toString().trim());
            CourseEntity course = courseRepository.findById(courseId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(course.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Course not found.");
            }
            cls.setCourse(course);
            if (cls.getSemester() == null) cls.setSemester(course.getSemester());
        }

        if (body.get("batchId") != null && !body.get("batchId").toString().isBlank()) {
            UUID batchId = UUID.fromString(body.get("batchId").toString().trim());
            BatchEntity batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found."));
            if (!actor.getInstituteCode().equalsIgnoreCase(batch.getInstituteCode())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found.");
            }
            cls.setBatch(batch);
        }

        ClassEntity saved = classRepository.save(cls);
        return formatClass(saved, actor);
    }

    @Transactional
    public Map<String, Object> updateClass(UserEntity actor, UUID classId, Map<String, Object> body) {
        ClassEntity cls = classRepository.findById(classId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Class not found."));
        requireSameInstitute(actor, cls);

        if (!"admin".equalsIgnoreCase(actor.getRole()) && (cls.getInstructor() == null || !cls.getInstructor().getId().equals(actor.getId()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are only permitted to edit your own classes.");
        }

        if (body.containsKey("title")) {
            String t = Objects.toString(body.get("title"), "").trim();
            if (t.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Class title cannot be empty.");
            cls.setTitle(t);
        }
        if (body.containsKey("subject")) cls.setSubject(trimOrNull(body.get("subject")));
        if (body.containsKey("description")) cls.setDescription(trimOrNull(body.get("description")));
        if (body.containsKey("topic")) cls.setTopic(trimOrNull(body.get("topic")));
        if (body.containsKey("room")) cls.setRoom(trimOrNull(body.get("room")));
        if (body.containsKey("semester")) cls.setSemester(trimOrNull(body.get("semester")));
        if (body.containsKey("sessionType")) {
            String st = trimOrNull(body.get("sessionType"));
            if (st != null) cls.setSessionType(st.toUpperCase(Locale.ROOT));
        }
        if (body.containsKey("classDate")) {
            String d = Objects.toString(body.get("classDate"), "").trim();
            if (!d.isEmpty()) cls.setClassDate(d);
        }
        if (body.containsKey("startTime")) {
            String s = Objects.toString(body.get("startTime"), "").trim();
            if (!s.isEmpty()) cls.setStartTime(s);
        }
        if (body.containsKey("endTime")) {
            String e = Objects.toString(body.get("endTime"), "").trim();
            if (!e.isEmpty()) cls.setEndTime(e);
        }
        validateTimeRange(cls.getStartTime(), cls.getEndTime());

        if (body.get("durationMinutes") instanceof Number n && n.intValue() > 0) {
            cls.setDurationMinutes(n.intValue());
        } else {
            cls.setDurationMinutes(calculateDurationMinutes(cls.getStartTime(), cls.getEndTime()));
        }
        if (body.get("status") != null && !body.get("status").toString().isBlank()) {
            cls.setStatus(body.get("status").toString().trim());
        }
        if (body.containsKey("thumbnailUrl")) cls.setThumbnailUrl(trimOrNull(body.get("thumbnailUrl")));

        if (body.containsKey("googleMeetUrl") || body.containsKey("meetLink")) {
            String url = body.containsKey("googleMeetUrl")
                    ? Objects.toString(body.get("googleMeetUrl"), "").trim()
                    : Objects.toString(body.get("meetLink"), "").trim();
            cls.setGoogleMeetUrl(url.isEmpty() ? null : validateAndNormalizeMeetUrl(url));
        }

        if (body.get("courseId") != null && !body.get("courseId").toString().isBlank()) {
            courseRepository.findById(UUID.fromString(body.get("courseId").toString().trim()))
                    .filter(c -> actor.getInstituteCode().equalsIgnoreCase(c.getInstituteCode()))
                    .ifPresent(cls::setCourse);
        }

        if (body.get("batchId") != null && !body.get("batchId").toString().isBlank()) {
            batchRepository.findById(UUID.fromString(body.get("batchId").toString().trim()))
                    .filter(b -> actor.getInstituteCode().equalsIgnoreCase(b.getInstituteCode()))
                    .ifPresent(cls::setBatch);
        }

        return formatClass(classRepository.save(cls), actor);
    }

    @Transactional
    public void deleteClass(UserEntity actor, UUID classId) {
        ClassEntity cls = classRepository.findById(classId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Class not found."));
        requireSameInstitute(actor, cls);

        if (!"admin".equalsIgnoreCase(actor.getRole()) && (cls.getInstructor() == null || !cls.getInstructor().getId().equals(actor.getId()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are only permitted to delete your own classes.");
        }

        classRepository.delete(cls);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllClassesForAdmin(String instituteCode) {
        if (instituteCode == null || instituteCode.isBlank()) {
            return List.of();
        }
        return classRepository.findAllByInstituteCode(instituteCode).stream()
                .map(c -> formatClass(c, null))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getInstructorClasses(UUID instructorId) {
        return classRepository.findByInstructorIdOrderByCreatedAtDesc(instructorId).stream()
                .map(c -> formatClass(c, null))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getStudentClasses(UserEntity student) {
        List<EnrollmentEntity> enrollments = enrollmentRepository.findByStudentId(student.getId());
        if (enrollments.isEmpty()) {
            return Collections.emptyList();
        }

        List<UUID> batchIds = enrollments.stream()
                .map(EnrollmentEntity::getBatch)
                .filter(Objects::nonNull)
                .map(BatchEntity::getId)
                .collect(Collectors.toList());

        List<UUID> courseIds = enrollments.stream()
                .map(EnrollmentEntity::getCourse)
                .filter(Objects::nonNull)
                .map(CourseEntity::getId)
                .collect(Collectors.toList());

        Set<UUID> seenClassIds = new HashSet<>();
        List<ClassEntity> eligibleClasses = new ArrayList<>();

        if (!batchIds.isEmpty()) {
            for (ClassEntity cls : classRepository.findByBatchIdIn(batchIds)) {
                if (seenClassIds.add(cls.getId())) eligibleClasses.add(cls);
            }
        }
        if (!courseIds.isEmpty()) {
            for (ClassEntity cls : classRepository.findByCourseIdIn(courseIds)) {
                if (seenClassIds.add(cls.getId())) eligibleClasses.add(cls);
            }
        }

        return eligibleClasses.stream()
                .map(c -> formatClass(c, student))
                .collect(Collectors.toList());
    }

    @Transactional
    public Map<String, Object> joinClass(UserEntity user, UUID classId) {
        ClassEntity cls = classRepository.findById(classId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Class not found."));
        requireSameInstitute(user, cls);

        if ("student".equalsIgnoreCase(user.getRole())) {
            boolean isEnrolled = false;
            if (cls.getBatch() != null) {
                isEnrolled = enrollmentRepository.existsByStudentIdAndBatchId(user.getId(), cls.getBatch().getId());
            }
            if (!isEnrolled && cls.getCourse() != null) {
                isEnrolled = enrollmentRepository.existsByStudentIdAndCourseId(user.getId(), cls.getCourse().getId());
            }
            if (!isEnrolled) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied. You are not enrolled in the course or batch for this class.");
            }
        }

        if (cls.getGoogleMeetUrl() == null || cls.getGoogleMeetUrl().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No Google Meet link has been configured for this class.");
        }

        ClassTimingInfo timing = checkClassTiming(cls);
        if (timing.isCompleted || "Cancelled".equalsIgnoreCase(cls.getStatus())) {
            throw new ResponseStatusException(HttpStatus.GONE, "This meeting link has expired or the class has been cancelled.");
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("classId", cls.getId().toString());
        response.put("title", cls.getTitle());
        response.put("googleMeetUrl", cls.getGoogleMeetUrl());
        response.put("status", timing.isLiveNow ? "Live" : cls.getStatus());
        response.put("hasStarted", timing.hasStarted);
        response.put("isLiveNow", timing.isLiveNow);
        response.put("message", timing.hasStarted ? "Opening Google Meet session..." : "Class has not started yet. Please wait until scheduled start time.");
        return response;
    }

    private void validateTimeRange(String startStr, String endStr) {
        try {
            LocalTime start = LocalTime.parse(startStr.trim());
            LocalTime end = LocalTime.parse(endStr.trim());
            if (!end.isAfter(start)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End time must be after start time.");
            }
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (Exception ignored) {
            // Allow non-ISO display strings if provided by legacy clients
        }
    }

    private static class ClassTimingInfo {
        boolean hasStarted;
        boolean isLiveNow;
        boolean isCompleted;
    }

    private ClassTimingInfo checkClassTiming(ClassEntity cls) {
        ClassTimingInfo info = new ClassTimingInfo();
        try {
            LocalDate date = LocalDate.parse(cls.getClassDate().trim());
            LocalTime start = LocalTime.parse(cls.getStartTime().trim());
            LocalTime end = LocalTime.parse(cls.getEndTime().trim());

            LocalDateTime startDateTime = LocalDateTime.of(date, start);
            LocalDateTime endDateTime = LocalDateTime.of(date, end);
            LocalDateTime now = LocalDateTime.now();

            info.hasStarted = now.isAfter(startDateTime.minusMinutes(15));
            info.isLiveNow = now.isAfter(startDateTime.minusMinutes(15)) && now.isBefore(endDateTime);
            info.isCompleted = now.isAfter(endDateTime) || "Completed".equalsIgnoreCase(cls.getStatus());
        } catch (Exception e) {
            info.hasStarted = false;
            info.isLiveNow = false;
            info.isCompleted = "Completed".equalsIgnoreCase(cls.getStatus());
        }
        return info;
    }

    private int calculateDurationMinutes(String startStr, String endStr) {
        try {
            LocalTime start = LocalTime.parse(startStr.trim());
            LocalTime end = LocalTime.parse(endStr.trim());
            long mins = java.time.Duration.between(start, end).toMinutes();
            return mins > 0 ? (int) mins : 60;
        } catch (Exception e) {
            return 60;
        }
    }

    public Map<String, Object> formatClass(ClassEntity c, UserEntity viewer) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", c.getId().toString());
        map.put("title", c.getTitle());
        map.put("subject", c.getSubject() != null ? c.getSubject() : "");
        map.put("topic", c.getTopic() != null ? c.getTopic() : "");
        map.put("room", c.getRoom() != null ? c.getRoom() : "");
        map.put("semester", c.getSemester() != null ? c.getSemester() : "");
        map.put("sessionType", c.getSessionType() != null ? c.getSessionType() : "LECTURE");
        map.put("description", c.getDescription() != null ? c.getDescription() : "");
        map.put("classDate", c.getClassDate());
        map.put("startTime", c.getStartTime());
        map.put("endTime", c.getEndTime());
        map.put("durationMinutes", c.getDurationMinutes());
        map.put("duration", (c.getDurationMinutes() != null ? c.getDurationMinutes() : 60) + " mins");
        map.put("googleMeetUrl", c.getGoogleMeetUrl());
        map.put("meetLink", c.getGoogleMeetUrl());
        map.put("thumbnailUrl", c.getThumbnailUrl());
        map.put("createdAt", c.getCreatedAt() != null ? c.getCreatedAt().toString() : null);

        if (c.getInstructor() != null) {
            map.put("instructorId", c.getInstructor().getId().toString());
            map.put("instructorName", c.getInstructor().getName());
            map.put("instructorEmail", c.getInstructor().getEmail());
        }
        if (c.getCourse() != null) {
            map.put("courseId", c.getCourse().getId().toString());
            map.put("courseName", c.getCourse().getCourseName());
        }
        if (c.getBatch() != null) {
            map.put("batchId", c.getBatch().getId().toString());
            map.put("batchName", c.getBatch().getBatchName());
        }

        ClassTimingInfo timing = checkClassTiming(c);
        String calculatedStatus;
        if ("Cancelled".equalsIgnoreCase(c.getStatus())) {
            calculatedStatus = "Cancelled";
        } else if (timing.isCompleted) {
            calculatedStatus = "Completed";
        } else if (timing.isLiveNow) {
            calculatedStatus = "Live";
        } else {
            calculatedStatus = "Upcoming";
        }

        boolean hasLink = c.getGoogleMeetUrl() != null && !c.getGoogleMeetUrl().isBlank();
        map.put("status", calculatedStatus);
        map.put("hasMeetLink", hasLink);
        map.put("canJoin", hasLink && timing.hasStarted && !timing.isCompleted && !"Cancelled".equalsIgnoreCase(c.getStatus()));
        map.put("isLiveNow", timing.isLiveNow && !"Cancelled".equalsIgnoreCase(c.getStatus()));
        map.put("isCompleted", timing.isCompleted);
        map.put("notStartedYet", !timing.hasStarted);
        map.put("statusMessage", "Cancelled".equalsIgnoreCase(c.getStatus())
                ? "Class cancelled"
                : timing.isCompleted
                ? "Class completed / meeting expired"
                : !hasLink
                ? "No meeting link attached"
                : !timing.hasStarted
                ? "Class has not started yet"
                : "Class is live now");

        return map;
    }

    private String trimOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
