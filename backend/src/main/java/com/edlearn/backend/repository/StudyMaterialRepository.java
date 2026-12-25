package com.edlearn.backend.repository;

import com.edlearn.backend.model.StudyMaterialEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface StudyMaterialRepository extends JpaRepository<StudyMaterialEntity, UUID> {
    List<StudyMaterialEntity> findByInstituteCodeIgnoreCaseOrderByCreatedAtDesc(String instituteCode);
    List<StudyMaterialEntity> findByUploadedByIdOrderByCreatedAtDesc(UUID uploadedById);
    List<StudyMaterialEntity> findByCourseIdInOrderByCreatedAtDesc(List<UUID> courseIds);
    List<StudyMaterialEntity> findByBatchIdInOrderByCreatedAtDesc(List<UUID> batchIds);
    List<StudyMaterialEntity> findByClassroomIdInOrderByCreatedAtDesc(List<UUID> classroomIds);
}
