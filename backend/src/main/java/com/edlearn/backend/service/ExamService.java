package com.edlearn.backend.service;

import com.edlearn.backend.model.EnrollmentEntity;
import com.edlearn.backend.model.ExamAttemptEntity;
import com.edlearn.backend.model.ExamEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.EnrollmentRepository;
import com.edlearn.backend.repository.ExamAttemptRepository;
import com.edlearn.backend.repository.ExamRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

@Service
public class ExamService {

    private final ExamRepository examRepository;
    private final ExamAttemptRepository attemptRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Autowired
    public ExamService(ExamRepository examRepository,
                       ExamAttemptRepository attemptRepository,
                       EnrollmentRepository enrollmentRepository) {
        this.examRepository = examRepository;
        this.attemptRepository = attemptRepository;
        this.enrollmentRepository = enrollmentRepository;
    }

    public ExamService(ExamRepository examRepository, ExamAttemptRepository attemptRepository) {
        this(examRepository, attemptRepository, null);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getExams(UserEntity actor) {
        String role = actor.getRole().toLowerCase(Locale.ROOT);
        String instCode = actor.getInstituteCode();
        if (instCode == null || instCode.isBlank()) return List.of();
        List<ExamEntity> exams;

        if ("student".equals(role)) {
            exams = examRepository.findByInstituteCodeIgnoreCaseAndStatusIgnoreCaseOrderByCreatedAtDesc(instCode, "Published");
        } else {
            exams = examRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode);
        }

        return exams.stream()
                .filter(e -> !"teacher".equals(role) || (e.getCreatedBy() != null && e.getCreatedBy().getId().equals(actor.getId())))
                .filter(e -> !"student".equals(role) || isAssignedToStudent(actor, e))
                .map(e -> toExamSummary(e, actor)).toList();
    }

    @Transactional
    public Map<String, Object> getExamDetails(UserEntity actor, UUID examId) {
        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(actor, exam, "teacher".equalsIgnoreCase(actor.getRole()));

        String role = actor.getRole().toLowerCase(Locale.ROOT);
        Map<String, Object> map = toExamSummary(exam, actor);

        List<Map<String, Object>> questions = parseQuestions(exam.getQuestionsJson());
        if ("student".equals(role)) {
            // Check student's attempt status
            Optional<ExamAttemptEntity> attemptOpt = attemptRepository.findByExamAndStudent(exam, actor);
            boolean showCorrect = exam.getResultsReleased() && attemptOpt.isPresent() && "SUBMITTED".equals(attemptOpt.get().getStatus());

            if (!showCorrect) {
                // Strip correct answer for exam security
                questions = questions.stream().map(q -> {
                    Map<String, Object> safe = new LinkedHashMap<>(q);
                    safe.remove("correctAnswer");
                    safe.remove("answer");
                    safe.remove("explanation");
                    return safe;
                }).toList();
            }

            if (attemptOpt.isPresent()) {
                ExamAttemptEntity attempt = attemptOpt.get();
                map.put("attemptId", attempt.getId());
                map.put("attemptStatus", attempt.getStatus());
                map.put("savedAnswers", parseAnswers(attempt.getAnswersJson()));
                if ("IN_PROGRESS".equals(attempt.getStatus())) {
                    long elapsedSeconds = Duration.between(attempt.getStartedAt(), LocalDateTime.now()).getSeconds();
                    long remainingSeconds = Math.max(0, (exam.getDurationMinutes() * 60L) - elapsedSeconds);
                    map.put("remainingSeconds", remainingSeconds);
                }
            }
        }

        map.put("questions", questions);
        return map;
    }

    @Transactional
    public Map<String, Object> startAttempt(UserEntity student, UUID examId) {
        if (!"student".equalsIgnoreCase(student.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only students can attempt examinations.");
        }

        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(student, exam, false);

        if (!"Published".equalsIgnoreCase(exam.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This examination is not open for attempts.");
        }

        Optional<ExamAttemptEntity> existingOpt = attemptRepository.findByExamAndStudent(exam, student);
        if (existingOpt.isPresent()) {
            ExamAttemptEntity existing = existingOpt.get();
            if ("SUBMITTED".equalsIgnoreCase(existing.getStatus()) || "EXPIRED".equalsIgnoreCase(existing.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "EXAM ALREADY SUBMITTED: You have already attempted this examination. One student = one attempt per exam.");
            }

            // Restore in-progress attempt
            long elapsedSeconds = Duration.between(existing.getStartedAt(), LocalDateTime.now()).getSeconds();
            long totalSeconds = exam.getDurationMinutes() * 60L;
            if (elapsedSeconds >= totalSeconds) {
                // Auto-submit expired attempt
                autoSubmitAttempt(existing, exam);
                throw new ResponseStatusException(HttpStatus.CONFLICT, "EXAM ALREADY SUBMITTED: Examination time limit has expired and your exam was auto-submitted.");
            }

            long remainingSeconds = totalSeconds - elapsedSeconds;
            Map<String, Object> restored = toAttemptResponse(existing, exam, remainingSeconds);
            restored.put("restored", true);
            return restored;
        }

        try {
            ExamAttemptEntity attempt = new ExamAttemptEntity();
            attempt.setExam(exam);
            attempt.setStudent(student);
            attempt.setAnswersJson("{}");
            attempt.setTotalMarks(exam.getTotalMarks());
            attempt.setStartedAt(LocalDateTime.now());
            attempt.setStatus("IN_PROGRESS");
            attempt = attemptRepository.save(attempt);

            long totalSeconds = exam.getDurationMinutes() * 60L;
            return toAttemptResponse(attempt, exam, totalSeconds);
        } catch (DataIntegrityViolationException ex) {
            // Concurrency guard: unique constraint violated
            ExamAttemptEntity existing = attemptRepository.findByExamAndStudent(exam, student)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate attempt blocked."));
            if ("SUBMITTED".equalsIgnoreCase(existing.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "EXAM ALREADY SUBMITTED: You have already attempted this examination.");
            }
            long elapsedSeconds = Duration.between(existing.getStartedAt(), LocalDateTime.now()).getSeconds();
            long remainingSeconds = Math.max(0, (exam.getDurationMinutes() * 60L) - elapsedSeconds);
            return toAttemptResponse(existing, exam, remainingSeconds);
        }
    }

    @Transactional
    public Map<String, Object> saveAnswer(UserEntity student, UUID examId, Map<String, Object> body) {
        if (!"student".equalsIgnoreCase(student.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only students can submit answers.");
        }

        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(student, exam, false);
        if (body == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer data is required.");

        ExamAttemptEntity attempt = attemptRepository.findByExamAndStudent(exam, student)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No active exam attempt found. Start the exam first."));

        if (!"IN_PROGRESS".equalsIgnoreCase(attempt.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EXAM ALREADY SUBMITTED: Answers cannot be modified after submission.");
        }

        long elapsedSeconds = Duration.between(attempt.getStartedAt(), LocalDateTime.now()).getSeconds();
        if (elapsedSeconds >= exam.getDurationMinutes() * 60L) {
            autoSubmitAttempt(attempt, exam);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EXAM ALREADY SUBMITTED: Examination time limit expired. Exam has been auto-submitted.");
        }

        Map<String, String> answers = parseAnswers(attempt.getAnswersJson());
        if (body.get("answers") instanceof Map<?, ?> answerMap) {
            Set<String> questionIds = parseQuestions(exam.getQuestionsJson()).stream()
                    .map(question -> Objects.toString(question.get("id"), ""))
                    .collect(java.util.stream.Collectors.toSet());
            for (Map.Entry<?, ?> entry : answerMap.entrySet()) {
                String questionId = Objects.toString(entry.getKey());
                if (!questionIds.contains(questionId)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer references a question outside this examination.");
                answers.put(questionId, Objects.toString(entry.getValue(), ""));
            }
        } else if (body.get("questionId") != null) {
            String questionId = body.get("questionId").toString();
            boolean belongsToExam = parseQuestions(exam.getQuestionsJson()).stream()
                    .anyMatch(question -> questionId.equals(Objects.toString(question.get("id"), "")));
            if (!belongsToExam) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Question does not belong to this examination.");
            Object answer = body.containsKey("answer") ? body.get("answer") : body.get("selectedOption");
            if (answer == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An answer is required.");
            answers.put(questionId, answer.toString());
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide answers or a questionId and answer.");
        }
        attempt.setAnswersJson(writeJson(answers, "Invalid answers format."));

        attempt.setUpdatedAt(LocalDateTime.now());
        attemptRepository.save(attempt);

        long remainingSeconds = Math.max(0, (exam.getDurationMinutes() * 60L) - elapsedSeconds);
        return Map.of("success", true, "remainingSeconds", remainingSeconds, "savedAnswers", parseAnswers(attempt.getAnswersJson()));
    }

    @Transactional
    public Map<String, Object> submitExam(UserEntity student, UUID examId, Map<String, Object> body) {
        if (!"student".equalsIgnoreCase(student.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only students can submit examinations.");
        }

        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(student, exam, false);

        ExamAttemptEntity attempt = attemptRepository.findByExamAndStudent(exam, student)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No exam attempt found. Start the exam before submitting."));

        if ("SUBMITTED".equalsIgnoreCase(attempt.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EXAM ALREADY SUBMITTED: Duplicate submission is blocked. You have already submitted this exam.");
        }

        if (body != null && body.containsKey("answers")) {
            if (!(body.get("answers") instanceof Map<?, ?> answerMap)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answers must be an object keyed by question id.");
            }
            Set<String> questionIds = parseQuestions(exam.getQuestionsJson()).stream()
                    .map(question -> Objects.toString(question.get("id"), ""))
                    .collect(java.util.stream.Collectors.toSet());
            Map<String, String> answers = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : answerMap.entrySet()) {
                String questionId = Objects.toString(entry.getKey());
                if (!questionIds.contains(questionId)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Answer references a question outside this examination.");
                answers.put(questionId, Objects.toString(entry.getValue(), ""));
            }
            attempt.setAnswersJson(writeJson(answers, "Invalid answers format."));
        }

        // Calculate score on the backend
        int score = calculateScore(exam.getQuestionsJson(), attempt.getAnswersJson(), exam.getTotalMarks());
        attempt.setObtainedMarks(score);
        attempt.setSubmittedAt(LocalDateTime.now());
        attempt.setStatus("SUBMITTED");
        attempt.setUpdatedAt(LocalDateTime.now());
        attempt = attemptRepository.save(attempt);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("examId", exam.getId());
        response.put("attemptId", attempt.getId());
        response.put("status", "SUBMITTED");
        response.put("submittedAt", attempt.getSubmittedAt());
        response.put("message", "EXAM SUBMITTED SUCCESSFULLY");
        response.put("resultsReleased", exam.getResultsReleased());

        if (exam.getResultsReleased()) {
            ScoreBreakdown breakdown = evaluateBreakdown(exam.getQuestionsJson(), attempt.getAnswersJson(), exam.getTotalMarks());
            int passingMarks = exam.getPassingMarks() != null ? exam.getPassingMarks() : (int) Math.ceil(exam.getTotalMarks() * 0.4);
            response.put("obtainedMarks", score);
            response.put("score", score);
            response.put("totalMarks", exam.getTotalMarks());
            response.put("passingMarks", passingMarks);
            response.put("passed", score >= passingMarks);
            response.put("percentage", exam.getTotalMarks() > 0 ? Math.round(((double) score / exam.getTotalMarks()) * 100.0) : 0);
            response.put("totalQuestions", breakdown.totalQuestions);
            response.put("correctAnswers", breakdown.correctAnswers);
            response.put("incorrectAnswers", breakdown.incorrectAnswers);
        } else {
            response.put("notice", "Results are pending administrator release.");
        }

        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getStudentAttempt(UserEntity actor, UUID examId) {
        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(actor, exam, false);

        ExamAttemptEntity attempt = attemptRepository.findByExamAndStudent(exam, actor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No attempt found for this examination."));

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("attemptId", attempt.getId());
        map.put("examId", exam.getId());
        map.put("title", exam.getTitle());
        map.put("status", attempt.getStatus());
        map.put("startedAt", attempt.getStartedAt());
        map.put("submittedAt", attempt.getSubmittedAt());
        map.put("totalMarks", attempt.getTotalMarks());
        map.put("resultsReleased", exam.getResultsReleased());

        if ("SUBMITTED".equalsIgnoreCase(attempt.getStatus())) {
            if (exam.getResultsReleased()) {
                ScoreBreakdown breakdown = evaluateBreakdown(exam.getQuestionsJson(), attempt.getAnswersJson(), attempt.getTotalMarks());
                int obtained = attempt.getObtainedMarks() != null ? attempt.getObtainedMarks() : 0;
                int passingMarks = exam.getPassingMarks() != null ? exam.getPassingMarks() : (int) Math.ceil(attempt.getTotalMarks() * 0.4);
                map.put("obtainedMarks", obtained);
                map.put("score", obtained);
                map.put("passingMarks", passingMarks);
                map.put("passed", obtained >= passingMarks);
                map.put("percentage", attempt.getTotalMarks() > 0
                        ? Math.round(((double) obtained / attempt.getTotalMarks()) * 100.0)
                        : 0);
                map.put("totalQuestions", breakdown.totalQuestions);
                map.put("correctAnswers", breakdown.correctAnswers);
                map.put("incorrectAnswers", breakdown.incorrectAnswers);
                map.put("questions", parseQuestions(exam.getQuestionsJson()));
                map.put("studentAnswers", parseAnswers(attempt.getAnswersJson()));
            } else {
                map.put("notice", "Examination results remain hidden until released by an administrator.");
            }
        }

        return map;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getStudentExamResults(UserEntity student) {
        String instCode = student.getInstituteCode();
        if (instCode == null || instCode.isBlank()) return List.of();
        List<ExamEntity> exams = examRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instCode);
        List<Map<String, Object>> results = new ArrayList<>();
        for (ExamEntity exam : exams) {
            if (!Boolean.TRUE.equals(exam.getResultsReleased())) continue;
            Optional<ExamAttemptEntity> attemptOpt = attemptRepository.findByExamAndStudent(exam, student);
            if (attemptOpt.isEmpty() || !"SUBMITTED".equalsIgnoreCase(attemptOpt.get().getStatus())) continue;
            ExamAttemptEntity att = attemptOpt.get();
            int obtained = att.getObtainedMarks() != null ? att.getObtainedMarks() : 0;
            int total = att.getTotalMarks();
            int passing = exam.getPassingMarks() != null ? exam.getPassingMarks() : (int) Math.ceil(total * 0.4);
            double pct = total > 0 ? Math.round(((double) obtained / total) * 1000.0) / 10.0 : 0.0;

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("examId", exam.getId().toString());
            row.put("attemptId", att.getId().toString());
            row.put("title", exam.getTitle());
            row.put("courseCode", exam.getCourseCode());
            row.put("courseName", exam.getCourseName());
            row.put("className", exam.getClassName());
            row.put("examDate", exam.getExamDate());
            row.put("startTime", exam.getStartTime());
            row.put("endTime", exam.getEndTime());
            row.put("obtainedMarks", obtained);
            row.put("score", obtained);
            row.put("totalMarks", total);
            row.put("passingMarks", passing);
            row.put("passed", obtained >= passing);
            row.put("percentage", pct);
            row.put("submittedAt", att.getSubmittedAt());
            results.add(row);
        }
        return results;
    }

    @Transactional
    public Map<String, Object> createExam(UserEntity creator, Map<String, Object> body) {
        if (body == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam details are required.");
        ExamEntity exam = new ExamEntity();
        String title = Objects.toString(body.get("title"), "").trim();
        if (title.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam title is required.");
        exam.setTitle(title);
        exam.setCourseCode(trimOrNull(body.get("courseCode")));
        exam.setCourseName(trimOrNull(body.get("courseName")));
        exam.setClassName(Objects.toString(body.get("className"), "").trim().isEmpty() ? "All Classes" : body.get("className").toString().trim());
        exam.setSectionName(trimOrNull(body.get("sectionName")));
        exam.setRoom(trimOrNull(body.get("room")));
        exam.setInvigilatorName(trimOrNull(body.get("invigilatorName")));
        if (creator.getInstituteCode() == null || creator.getInstituteCode().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is not linked to an institute.");
        }
        exam.setInstituteCode(creator.getInstituteCode());

        String examType = Objects.toString(body.getOrDefault("examType", "ONLINE"), "ONLINE").trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ONLINE", "OFFLINE").contains(examType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam type must be ONLINE or OFFLINE.");
        }
        exam.setExamType(examType);

        String startTime = trimOrNull(body.get("startTime"));
        String endTime = trimOrNull(body.get("endTime"));
        Integer computedDuration = null;
        if (startTime != null && endTime != null) {
            LocalTime st = parseLocalTime(startTime, "startTime");
            LocalTime et = parseLocalTime(endTime, "endTime");
            if (!et.isAfter(st)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam end time must be after start time.");
            }
            computedDuration = (int) Duration.between(st, et).toMinutes();
            exam.setStartTime(st.toString());
            exam.setEndTime(et.toString());
        } else if (startTime != null || endTime != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide both startTime and endTime.");
        }

        if (body.get("durationMinutes") != null) {
            exam.setDurationMinutes(((Number) body.get("durationMinutes")).intValue());
        } else if (computedDuration != null && computedDuration > 0) {
            exam.setDurationMinutes(computedDuration);
        } else {
            exam.setDurationMinutes(60);
        }
        exam.setTotalMarks(body.get("totalMarks") != null ? ((Number) body.get("totalMarks")).intValue() : 100);
        if (exam.getDurationMinutes() <= 0 || exam.getTotalMarks() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam duration and total marks must be positive.");
        }
        if (body.get("passingMarks") instanceof Number pm) {
            int p = pm.intValue();
            if (p < 0 || p > exam.getTotalMarks()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Passing marks must be between 0 and total marks.");
            }
            exam.setPassingMarks(p);
        }

        if (body.get("examDate") != null && !body.get("examDate").toString().isBlank()) {
            String rawDate = body.get("examDate").toString().trim();
            try {
                if (rawDate.contains("T")) {
                    exam.setExamDate(LocalDateTime.parse(rawDate));
                } else {
                    LocalDate d = LocalDate.parse(rawDate);
                    LocalTime t = exam.getStartTime() != null ? LocalTime.parse(exam.getStartTime()) : LocalTime.of(9, 0);
                    exam.setExamDate(LocalDateTime.of(d, t));
                }
            } catch (Exception ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "examDate must be a valid ISO date (YYYY-MM-DD or YYYY-MM-DDTHH:mm).");
            }
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam date is required.");
        }

        if (exam.getStartTime() == null || exam.getEndTime() == null) {
            LocalTime st = exam.getExamDate().toLocalTime();
            LocalTime et = st.plusMinutes(exam.getDurationMinutes());
            exam.setStartTime(st.toString());
            exam.setEndTime(et.toString());
        }

        checkExamOverlap(creator.getInstituteCode(), exam, null);

        Object questionsValue = body.get("questions");
        if (questionsValue == null && body.get("questionsJson") != null) questionsValue = parseQuestions(body.get("questionsJson").toString());
        List<Map<String, Object>> questions = toQuestionMaps(questionsValue);
        if ("ONLINE".equals(examType)) {
            if (questions.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one exam question is required.");
            int questionMarks = 0;
            for (Map<String, Object> question : questions) {
                if (Objects.toString(question.get("question"), Objects.toString(question.get("questionText"), Objects.toString(question.get("q"), ""))).isBlank())
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Every exam question must include question text.");
                int marks = question.get("marks") instanceof Number n ? n.intValue() : 0;
                if (marks <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Every exam question must have positive marks.");
                questionMarks += marks;
            }
            if (questionMarks != exam.getTotalMarks()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Question marks must add up to the exam total marks.");
        }
        exam.setQuestionsJson(writeJson(questions, "Invalid exam questions."));

        String status = Objects.toString(body.getOrDefault("status", "Published"), "Published");
        if (!Set.of("Published", "Draft").contains(status)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam status must be Draft or Published.");
        exam.setStatus(status);
        exam.setResultsReleased(Boolean.TRUE.equals(body.get("resultsReleased")));
        exam.setCreatedBy(creator);
        exam.setCreatedAt(LocalDateTime.now());
        exam.setUpdatedAt(LocalDateTime.now());

        ExamEntity saved = examRepository.save(exam);
        return toExamSummary(saved, creator);
    }

    @Transactional
    public Map<String, Object> updateExam(UserEntity actor, UUID examId, Map<String, Object> body) {
        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(actor, exam, true);

        if (body.containsKey("title")) {
            String t = Objects.toString(body.get("title"), "").trim();
            if (t.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam title is required.");
            exam.setTitle(t);
        }
        if (body.containsKey("courseCode")) exam.setCourseCode(trimOrNull(body.get("courseCode")));
        if (body.containsKey("courseName")) exam.setCourseName(trimOrNull(body.get("courseName")));
        if (body.containsKey("className") && body.get("className") != null && !body.get("className").toString().isBlank()) {
            exam.setClassName(body.get("className").toString().trim());
        }
        if (body.containsKey("sectionName")) exam.setSectionName(trimOrNull(body.get("sectionName")));
        if (body.containsKey("room")) exam.setRoom(trimOrNull(body.get("room")));
        if (body.containsKey("invigilatorName")) exam.setInvigilatorName(trimOrNull(body.get("invigilatorName")));
        if (body.containsKey("passingMarks") && body.get("passingMarks") instanceof Number pm) {
            exam.setPassingMarks(pm.intValue());
        }
        if (body.containsKey("startTime") && body.containsKey("endTime")) {
            LocalTime st = parseLocalTime(Objects.toString(body.get("startTime"), ""), "startTime");
            LocalTime et = parseLocalTime(Objects.toString(body.get("endTime"), ""), "endTime");
            if (!et.isAfter(st)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exam end time must be after start time.");
            }
            exam.setStartTime(st.toString());
            exam.setEndTime(et.toString());
            exam.setDurationMinutes((int) Duration.between(st, et).toMinutes());
        }
        if (body.containsKey("examDate") && body.get("examDate") != null && !body.get("examDate").toString().isBlank()) {
            String rawDate = body.get("examDate").toString().trim();
            try {
                if (rawDate.contains("T")) {
                    exam.setExamDate(LocalDateTime.parse(rawDate));
                } else {
                    LocalDate d = LocalDate.parse(rawDate);
                    LocalTime t = exam.getStartTime() != null ? LocalTime.parse(exam.getStartTime()) : LocalTime.of(9, 0);
                    exam.setExamDate(LocalDateTime.of(d, t));
                }
            } catch (Exception ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid examDate format.");
            }
        }
        if (body.containsKey("durationMinutes") && body.get("durationMinutes") instanceof Number d && d.intValue() > 0) {
            exam.setDurationMinutes(d.intValue());
        }
        if (body.containsKey("status")) {
            String s = Objects.toString(body.get("status"), "").trim();
            if (!Set.of("Published", "Draft", "Closed").contains(s)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid exam status.");
            }
            exam.setStatus(s);
        }
        checkExamOverlap(exam.getInstituteCode(), exam, exam.getId());
        exam.setUpdatedAt(LocalDateTime.now());
        return toExamSummary(examRepository.save(exam), actor);
    }

    @Transactional
    public void deleteExam(UserEntity actor, UUID examId) {
        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(actor, exam, true);
        attemptRepository.deleteAll(attemptRepository.findByExamOrderBySubmittedAtDesc(exam));
        examRepository.delete(exam);
    }

    @Transactional
    public Map<String, Object> releaseResults(UserEntity user, UUID examId, boolean release) {
        if (!"admin".equalsIgnoreCase(user.getRole()) && !"teacher".equalsIgnoreCase(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only teachers or administrators can release examination results.");
        }

        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(user, exam, true);

        exam.setResultsReleased(release);
        exam.setUpdatedAt(LocalDateTime.now());
        examRepository.save(exam);

        return Map.of("success", true, "examId", exam.getId(), "resultsReleased", release,
                "message", release ? "Examination results have been released to students." : "Examination results have been locked.");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getExamAttempts(UserEntity actor, UUID examId) {
        String role = actor.getRole().toLowerCase(Locale.ROOT);
        if (!"admin".equals(role) && !"teacher".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied.");
        }

        ExamEntity exam = examRepository.findById(examId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found."));
        checkExamAccess(actor, exam, true);

        return attemptRepository.findByExamOrderBySubmittedAtDesc(exam).stream().map(att -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", att.getId());
            m.put("studentId", att.getStudent().getId());
            m.put("studentName", att.getStudent().getName());
            m.put("rollNumber", att.getStudent().getRollNumber());
            m.put("email", att.getStudent().getEmail());
            m.put("status", att.getStatus());
            m.put("obtainedMarks", att.getObtainedMarks());
            m.put("totalMarks", att.getTotalMarks());
            m.put("startedAt", att.getStartedAt());
            m.put("submittedAt", att.getSubmittedAt());
            return m;
        }).toList();
    }

    private void autoSubmitAttempt(ExamAttemptEntity attempt, ExamEntity exam) {
        int score = calculateScore(exam.getQuestionsJson(), attempt.getAnswersJson(), exam.getTotalMarks());
        attempt.setObtainedMarks(score);
        attempt.setStatus("SUBMITTED");
        attempt.setSubmittedAt(attempt.getStartedAt().plusMinutes(exam.getDurationMinutes()));
        attempt.setUpdatedAt(LocalDateTime.now());
        attemptRepository.save(attempt);
    }

    int calculateScore(String questionsJson, String answersJson, int totalMarks) {
        List<Map<String, Object>> questions = parseQuestions(questionsJson);
        Map<String, String> answers = parseAnswers(answersJson);

        if (questions.isEmpty()) return 0;

        double score = 0;
        double fallbackPerQuestion = totalMarks / (double) questions.size();
        for (Map<String, Object> q : questions) {
            String qId = String.valueOf(q.get("id"));
            String correct = q.get("correctAnswer") != null ? q.get("correctAnswer").toString().trim()
                    : (q.get("answer") != null ? q.get("answer").toString().trim() : "");
            String given = answers.get(qId);
            double marks = q.get("marks") instanceof Number n && n.doubleValue() > 0 ? n.doubleValue() : fallbackPerQuestion;
            boolean matches = "MCQ_MULTI".equalsIgnoreCase(Objects.toString(q.get("questionType"), ""))
                    ? normalizeMultiAnswer(given).equals(normalizeMultiAnswer(correct))
                    : normalizeAnswer(given).equals(normalizeAnswer(correct));
            if (given != null && matches) {
                score += marks;
            } else if (given != null && q.get("negativeMarks") instanceof Number penalty) {
                score -= Math.max(0, penalty.doubleValue());
            }
        }
        return (int) Math.round(Math.max(0, Math.min(totalMarks, score)));
    }

    private String normalizeAnswer(String answer) {
        return answer == null ? "" : answer.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private String normalizeMultiAnswer(String answer) {
        if (answer == null) return "";
        return Arrays.stream(answer.replace("[", "").replace("]", "").split(","))
                .map(this::normalizeAnswer).filter(value -> !value.isBlank()).sorted().reduce((a, b) -> a + "," + b).orElse("");
    }

    private List<Map<String, Object>> toQuestionMaps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> raw)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Questions must be objects.");
            Map<String, Object> question = new LinkedHashMap<>();
            raw.forEach((key, questionValue) -> question.put(Objects.toString(key), questionValue));
            result.add(question);
        }
        return result;
    }

    private String writeJson(Object value, String message) {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    }

    private void checkExamAccess(UserEntity actor, ExamEntity exam, boolean ownerRequired) {
        String userInstitute = actor.getInstituteCode();
        if (userInstitute == null || userInstitute.isBlank() || exam.getInstituteCode() == null
                || !exam.getInstituteCode().equalsIgnoreCase(userInstitute)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found.");
        }
        if ("admin".equalsIgnoreCase(actor.getRole())) return;
        if ("student".equalsIgnoreCase(actor.getRole())) {
            if (ownerRequired || !"Published".equalsIgnoreCase(exam.getStatus()) || !isAssignedToStudent(actor, exam)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Examination not found.");
            return;
        }
        if (ownerRequired && (exam.getCreatedBy() == null || !exam.getCreatedBy().getId().equals(actor.getId()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only manage examinations you created.");
        }
    }

    private static class ScoreBreakdown {
        int totalQuestions;
        int correctAnswers;
        int incorrectAnswers;
    }

    private ScoreBreakdown evaluateBreakdown(String questionsJson, String answersJson, int totalMarks) {
        ScoreBreakdown b = new ScoreBreakdown();
        List<Map<String, Object>> questions = parseQuestions(questionsJson);
        Map<String, String> answers = parseAnswers(answersJson);
        b.totalQuestions = questions.size();
        for (Map<String, Object> q : questions) {
            String qId = String.valueOf(q.get("id"));
            String correct = q.get("correctAnswer") != null ? q.get("correctAnswer").toString().trim()
                    : (q.get("answer") != null ? q.get("answer").toString().trim() : "");
            String given = answers.get(qId);
            boolean matches = "MCQ_MULTI".equalsIgnoreCase(Objects.toString(q.get("questionType"), ""))
                    ? normalizeMultiAnswer(given).equals(normalizeMultiAnswer(correct))
                    : normalizeAnswer(given).equals(normalizeAnswer(correct));
            if (given != null && !given.isBlank() && matches) {
                b.correctAnswers++;
            } else {
                b.incorrectAnswers++;
            }
        }
        return b;
    }

    private LocalTime parseLocalTime(String raw, String fieldName) {
        try {
            return LocalTime.parse(raw.trim());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, fieldName + " must be in HH:mm format (e.g. 10:30).");
        }
    }

    private void checkExamOverlap(String instituteCode, ExamEntity candidate, UUID excludeId) {
        if (candidate.getExamDate() == null || candidate.getStartTime() == null || candidate.getEndTime() == null) return;
        LocalDate date = candidate.getExamDate().toLocalDate();
        LocalTime start;
        LocalTime end;
        try {
            start = LocalTime.parse(candidate.getStartTime());
            end = LocalTime.parse(candidate.getEndTime());
        } catch (Exception ex) {
            return;
        }
        List<ExamEntity> existingList = examRepository.findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(instituteCode);
        for (ExamEntity existing : existingList) {
            if (excludeId != null && excludeId.equals(existing.getId())) continue;
            if (existing.getExamDate() == null || !date.equals(existing.getExamDate().toLocalDate())) continue;
            if (candidate.getClassName() != null && existing.getClassName() != null
                    && !candidate.getClassName().equalsIgnoreCase(existing.getClassName())) continue;
            if (candidate.getSectionName() != null && existing.getSectionName() != null
                    && !candidate.getSectionName().equalsIgnoreCase(existing.getSectionName())) continue;
            if (existing.getStartTime() == null || existing.getEndTime() == null) continue;
            try {
                LocalTime exStart = LocalTime.parse(existing.getStartTime());
                LocalTime exEnd = LocalTime.parse(existing.getEndTime());
                if (start.isBefore(exEnd) && end.isAfter(exStart)) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Exam schedule overlaps with '" + existing.getTitle() + "' (" + existing.getStartTime() + " - " + existing.getEndTime() + ")."
                    );
                }
            } catch (ResponseStatusException rse) {
                throw rse;
            } catch (Exception ignored) {}
        }
    }

    private String trimOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private boolean isAssignedToStudent(UserEntity student, ExamEntity exam) {
        String assignedClass = exam.getClassName();
        String studentClass = student.getClassName();
        if (assignedClass != null && !assignedClass.isBlank() && studentClass != null && !studentClass.isBlank()
                && assignedClass.trim().equalsIgnoreCase(studentClass.trim())) {
            if (exam.getSectionName() == null || exam.getSectionName().isBlank()) return true;
            return true;
        }
        if ("All Classes".equalsIgnoreCase(assignedClass)) return true;
        if (enrollmentRepository != null) {
            List<EnrollmentEntity> enrollments = enrollmentRepository.findByStudentId(student.getId());
            String code = exam.getCourseCode() == null ? "" : exam.getCourseCode().trim();
            String name = exam.getCourseName() == null ? "" : exam.getCourseName().trim();
            for (EnrollmentEntity e : enrollments) {
                if (e.getCourse() != null) {
                    if (!code.isEmpty() && e.getCourse().getCourseCode() != null && code.equalsIgnoreCase(e.getCourse().getCourseCode().trim())) {
                        return true;
                    }
                    if (!name.isEmpty() && e.getCourse().getCourseName() != null && name.equalsIgnoreCase(e.getCourse().getCourseName().trim())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private Map<String, Object> toExamSummary(ExamEntity e, UserEntity actor) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", e.getId());
        map.put("title", e.getTitle());
        map.put("courseCode", e.getCourseCode() != null ? e.getCourseCode() : "");
        map.put("code", e.getCourseCode() != null ? e.getCourseCode() : "");
        map.put("courseName", e.getCourseName() != null ? e.getCourseName() : "");
        map.put("subject", e.getCourseName() != null ? e.getCourseName() : "");
        map.put("className", e.getClassName());
        map.put("sectionName", e.getSectionName());
        map.put("room", e.getRoom());
        map.put("invigilatorName", e.getInvigilatorName());
        map.put("examType", e.getExamType() != null ? e.getExamType() : "ONLINE");
        map.put("durationMinutes", e.getDurationMinutes());
        map.put("totalMarks", e.getTotalMarks());
        map.put("passingMarks", e.getPassingMarks() != null ? e.getPassingMarks() : (int) Math.ceil(e.getTotalMarks() * 0.4));
        map.put("examDate", e.getExamDate());
        map.put("startTime", e.getStartTime());
        map.put("endTime", e.getEndTime());
        map.put("status", e.getStatus());
        map.put("resultsReleased", e.getResultsReleased());

        if ("student".equalsIgnoreCase(actor.getRole())) {
            Optional<ExamAttemptEntity> attemptOpt = attemptRepository.findByExamAndStudent(e, actor);
            if (attemptOpt.isPresent()) {
                ExamAttemptEntity att = attemptOpt.get();
                map.put("attemptStatus", att.getStatus());
                map.put("hasAttempted", true);
                map.put("isSubmitted", "SUBMITTED".equalsIgnoreCase(att.getStatus()));
                if ("SUBMITTED".equalsIgnoreCase(att.getStatus()) && e.getResultsReleased()) {
                    map.put("score", att.getObtainedMarks());
                    map.put("obtainedMarks", att.getObtainedMarks());
                }
            } else {
                map.put("attemptStatus", "NOT_STARTED");
                map.put("hasAttempted", false);
                map.put("isSubmitted", false);
            }
        }

        return map;
    }

    private Map<String, Object> toAttemptResponse(ExamAttemptEntity attempt, ExamEntity exam, long remainingSeconds) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("attemptId", attempt.getId());
        map.put("examId", exam.getId());
        map.put("title", exam.getTitle());
        map.put("durationMinutes", exam.getDurationMinutes());
        map.put("totalMarks", exam.getTotalMarks());
        map.put("startedAt", attempt.getStartedAt());
        map.put("remainingSeconds", remainingSeconds);
        map.put("status", attempt.getStatus());
        map.put("savedAnswers", parseAnswers(attempt.getAnswersJson()));

        // Strip correct answers and explanations for exam security
        List<Map<String, Object>> safeQuestions = parseQuestions(exam.getQuestionsJson()).stream().map(q -> {
            Map<String, Object> safe = new LinkedHashMap<>(q);
            safe.remove("correctAnswer");
            safe.remove("answer");
            safe.remove("explanation");
            return safe;
        }).toList();
        map.put("questions", safeQuestions);

        return map;
    }

    private List<Map<String, Object>> parseQuestions(String json) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            return objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private Map<String, String> parseAnswers(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            Map<String, Object> raw = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            Map<String, String> result = new LinkedHashMap<>();
            raw.forEach((k, v) -> result.put(k, v != null ? v.toString() : ""));
            return result;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }
}
