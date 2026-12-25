package com.edlearn.backend.repository;

import com.edlearn.backend.model.AcademicPlanEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AcademicPlanRepository extends JpaRepository<AcademicPlanEntity, UUID> {
    List<AcademicPlanEntity> findByInstituteCodeIgnoreCaseOrderByStartDateAsc(String instituteCode);
    List<AcademicPlanEntity> findByInstituteCodeIgnoreCaseAndAcademicYearIgnoreCaseOrderByStartDateAsc(String instituteCode, String academicYear);
}
