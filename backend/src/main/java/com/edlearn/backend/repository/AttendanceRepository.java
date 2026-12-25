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

    @Query("SELECT a FROM AttendanceEntity a WHERE a.liveClass.classroom.instituteCode IS NOT NULL AND LOWER(a.liveClass.classroom.instituteCode) = LOWER(:instituteCode)")
    List<AttendanceEntity> findByInstituteCode(@Param("instituteCode") String instituteCode);
}
