package com.edlearn.backend.repository;

import com.edlearn.backend.model.AttendanceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AttendanceRepository extends JpaRepository<AttendanceEntity, UUID> {

    Optional<AttendanceEntity> findByLiveClassIdAndUserId(UUID liveClassId, UUID userId);

    List<AttendanceEntity> findByLiveClassIdOrderByJoinTimeAsc(UUID liveClassId);

    List<AttendanceEntity> findByUserIdOrderByJoinTimeDesc(UUID userId);

    long countByLiveClassIdAndStatus(UUID liveClassId, String status);

        @Query("SELECT COUNT(a) FROM AttendanceEntity a WHERE LOWER(a.liveClass.classroom.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(a.user.instituteCode) = LOWER(:instituteCode) AND LOWER(a.user.role) = 'student'")
    long countByInstituteCode(@Param("instituteCode") String instituteCode);

    @Query("SELECT COUNT(a) FROM AttendanceEntity a WHERE LOWER(a.liveClass.classroom.instituteCode) = LOWER(:instituteCode) " +
            "AND LOWER(a.user.instituteCode) = LOWER(:instituteCode) AND LOWER(a.user.role) = 'student' " +
            "AND UPPER(a.status) IN ('PRESENT', 'LATE')")
    long countPresentByInstituteCode(@Param("instituteCode") String instituteCode);
}
