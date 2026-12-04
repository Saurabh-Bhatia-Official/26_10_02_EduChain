package com.edlearn.backend.repository;

import com.edlearn.backend.model.EnrollmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EnrollmentRepository extends JpaRepository<EnrollmentEntity, UUID> {
    List<EnrollmentEntity> findByStudentId(UUID studentId);
    List<EnrollmentEntity> findByCourseId(UUID courseId);
    List<EnrollmentEntity> findByBatchId(UUID batchId);
    Optional<EnrollmentEntity> findByStudentIdAndCourseIdAndBatchId(UUID studentId, UUID courseId, UUID batchId);
    boolean existsByStudentIdAndCourseId(UUID studentId, UUID courseId);
    boolean existsByStudentIdAndBatchId(UUID studentId, UUID batchId);
    long countByBatchId(UUID batchId);
    long countByCourseId(UUID courseId);
    long countByStudentId(UUID studentId);

        @Query("SELECT e FROM EnrollmentEntity e WHERE LOWER(e.course.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(e.student.instituteCode) = LOWER(:instituteCode) " +
            "AND (e.batch IS NULL OR LOWER(e.batch.instituteCode) = LOWER(:instituteCode)) ORDER BY e.enrollmentDate DESC")
    List<EnrollmentEntity> findAllByInstituteCode(@Param("instituteCode") String instituteCode);

        @Query("SELECT e FROM EnrollmentEntity e WHERE e.student.id = :studentId AND LOWER(e.course.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(e.student.instituteCode) = LOWER(:instituteCode) AND (e.batch IS NULL OR LOWER(e.batch.instituteCode) = LOWER(:instituteCode))")
    List<EnrollmentEntity> findByStudentIdAndInstituteCode(@Param("studentId") UUID studentId, @Param("instituteCode") String instituteCode);

        @Query("SELECT e FROM EnrollmentEntity e WHERE e.course.id = :courseId AND LOWER(e.course.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(e.student.instituteCode) = LOWER(:instituteCode) AND (e.batch IS NULL OR LOWER(e.batch.instituteCode) = LOWER(:instituteCode))")
    List<EnrollmentEntity> findByCourseIdAndInstituteCode(@Param("courseId") UUID courseId, @Param("instituteCode") String instituteCode);

        @Query("SELECT e FROM EnrollmentEntity e WHERE e.batch.id = :batchId AND LOWER(e.course.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(e.student.instituteCode) = LOWER(:instituteCode) AND LOWER(e.batch.instituteCode) = LOWER(:instituteCode)")
    List<EnrollmentEntity> findByBatchIdAndInstituteCode(@Param("batchId") UUID batchId, @Param("instituteCode") String instituteCode);

        @Query("SELECT COUNT(e) FROM EnrollmentEntity e WHERE e.course.id = :courseId AND LOWER(e.course.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(e.student.instituteCode) = LOWER(:instituteCode) AND (e.batch IS NULL OR LOWER(e.batch.instituteCode) = LOWER(:instituteCode))")
        long countByCourseIdAndInstituteCode(@Param("courseId") UUID courseId, @Param("instituteCode") String instituteCode);

        @Query("SELECT COUNT(e) FROM EnrollmentEntity e WHERE e.batch.id = :batchId AND LOWER(e.course.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(e.student.instituteCode) = LOWER(:instituteCode) AND LOWER(e.batch.instituteCode) = LOWER(:instituteCode)")
        long countByBatchIdAndInstituteCode(@Param("batchId") UUID batchId, @Param("instituteCode") String instituteCode);
}
