package com.edlearn.backend.repository;

import com.edlearn.backend.model.SubjectEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SubjectRepository extends JpaRepository<SubjectEntity, UUID> {
    List<SubjectEntity> findByInstituteCodeIgnoreCaseOrderBySubjectNameAsc(String instituteCode);
    Optional<SubjectEntity> findByInstituteCodeIgnoreCaseAndSubjectCodeIgnoreCase(String instituteCode, String subjectCode);
}
