package com.edlearn.backend.repository;

import com.edlearn.backend.model.CourseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CourseRepository extends JpaRepository<CourseEntity, UUID> {
    List<CourseEntity> findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(String instituteCode);
    Optional<CourseEntity> findByIdAndInstituteCodeIgnoreCase(UUID id, String instituteCode);
    long countByIdAndInstituteCodeIgnoreCase(UUID id, String instituteCode);
    List<CourseEntity> findByInstructorIdOrderByCreatedAtDesc(UUID instructorId);
    List<CourseEntity> findByInstructorIdAndInstituteCodeIgnoreCaseOrderByCreatedAtDesc(UUID instructorId, String instituteCode);
    Optional<CourseEntity> findByCourseCodeIgnoreCase(String courseCode);
    Optional<CourseEntity> findByCourseNameIgnoreCase(String courseName);
}
