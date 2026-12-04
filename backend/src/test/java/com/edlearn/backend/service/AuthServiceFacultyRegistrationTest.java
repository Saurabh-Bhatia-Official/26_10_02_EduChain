package com.edlearn.backend.service;

import com.edlearn.backend.dto.ApiResponse;
import com.edlearn.backend.dto.RegisterRequests.TeacherRegisterRequest;
import com.edlearn.backend.model.InstituteEntity;
import com.edlearn.backend.model.UserEntity;
import com.edlearn.backend.repository.InstituteRepository;
import com.edlearn.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthServiceFacultyRegistrationTest {
    private final InstituteRepository instituteRepository = mock(InstituteRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final PortalTokenService tokenService = mock(PortalTokenService.class);
    private final AuthService authService = new AuthService(instituteRepository, userRepository, tokenService);

    @Test
    void rejectsUnknownInstituteWithBadRequest() {
        when(instituteRepository.findByInstituteCodeIgnoreCase("INST-MISSING")).thenReturn(Optional.empty());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> authService.registerTeacher(request("INST-MISSING", "INS-001")));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals("A valid institute code is required.", error.getReason());
    }

    @Test
    void generatesInstituteScopedFacultyIdAndReturnsItInRegistrationNotice() {
        when(instituteRepository.findByInstituteCodeIgnoreCase("INST-NEW")).thenReturn(Optional.of(institute()));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ApiResponse response = authService.registerTeacher(request("INST-NEW", "  "));

        assertTrue(response.isSuccess());
        assertTrue(response.getMessage().contains("INST-NEW-FAC-"));
    }

    private TeacherRegisterRequest request(String instituteCode, String employeeId) {
        TeacherRegisterRequest request = new TeacherRegisterRequest();
        request.setEmail("faculty@example.edu");
        request.setFullName("Faculty Member");
        request.setPassword("a-unique-password");
        request.setInstituteCode(instituteCode);
        request.setEmployeeId(employeeId);
        return request;
    }

    private InstituteEntity institute() {
        InstituteEntity institute = new InstituteEntity();
        institute.setInstituteCode("INST-NEW");
        institute.setInstituteName("New Institute");
        return institute;
    }
}