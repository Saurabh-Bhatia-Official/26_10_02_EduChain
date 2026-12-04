package com.edlearn.backend.service;

import com.edlearn.backend.dto.ApiResponse;
import com.edlearn.backend.dto.RegisterRequests.StudentRegisterRequest;
import com.edlearn.backend.model.InstituteEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.InstituteRepository;
import com.edlearn.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthServiceStudentRegistrationTest {
    private final InstituteRepository instituteRepository = mock(InstituteRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final PortalTokenService tokenService = mock(PortalTokenService.class);
    private final AuthService authService = new AuthService(instituteRepository, userRepository, tokenService);

    @Test
    void generatesInstituteScopedStudentIdInsteadOfUsingClientSuppliedRollNumber() {
        InstituteEntity institute = new InstituteEntity();
        institute.setInstituteCode("INST-NEW");
        institute.setInstituteName("New Institute");
        when(instituteRepository.findByInstituteCodeIgnoreCase("INST-NEW")).thenReturn(Optional.of(institute));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StudentRegisterRequest request = new StudentRegisterRequest();
        request.setEmail("student@example.edu");
        request.setFullName("Student Example");
        request.setPassword("a-unique-password");
        request.setInstituteCode("inst-new");
        request.setCourse("BCA");
        request.setRollNumber("CLIENT-ROLL-001");

        ApiResponse response = authService.registerStudent(request);
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) response.getUser();

        assertTrue(response.isSuccess());
        assertTrue(user.get("rollNumber").toString().startsWith("INST-NEW-STU-"));
    }

    @Test
    void allowsStudentRegistrationWithoutClientSuppliedRollNumber() {
        InstituteEntity institute = new InstituteEntity();
        institute.setInstituteCode("INST-NEW");
        institute.setInstituteName("New Institute");
        when(instituteRepository.findByInstituteCodeIgnoreCase("INST-NEW")).thenReturn(Optional.of(institute));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StudentRegisterRequest request = new StudentRegisterRequest();
        request.setEmail("noroll@example.edu");
        request.setFullName("No Roll Student");
        request.setPassword("a-unique-password");
        request.setInstituteCode("inst-new");
        request.setCourse("BCA");

        ApiResponse response = authService.registerStudent(request);
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) response.getUser();

        assertTrue(response.isSuccess());
        assertTrue(user.get("rollNumber").toString().startsWith("INST-NEW-STU-"));
    }
}