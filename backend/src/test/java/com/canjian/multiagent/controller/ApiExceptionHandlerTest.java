package com.canjian.multiagent.controller;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void malformedRequestIsA400InsteadOf500() {
        var response = handler.handleFrameworkBadRequest(new HttpMessageNotReadableException("malformed"));
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(400, response.getBody().get("status"));
    }

    @Test
    void malformedMultipartUploadIsA400InsteadOf500() {
        var response = handler.handleFrameworkBadRequest(new MultipartException("malformed multipart body"));
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(400, response.getBody().get("status"));
    }

    @Test
    void unknownApiResourceIsA404InsteadOf500() throws Exception {
        var response = handler.handleNotFound(new NoResourceFoundException(HttpMethod.GET, "/api/not-mapped"));
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(404, response.getBody().get("status"));
    }

    @Test
    void databaseUniquenessConflictIsSanitized409() {
        var response = handler.handleDataConflict(new DataIntegrityViolationException("private SQL detail"));
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(409, response.getBody().get("status"));
    }

    @Test
    void staleConcurrentCheckpointMutationIsA409() {
        var response = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException("ModelContinuityCheckpoint", 7L)
        );
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(409, response.getBody().get("status"));
    }

    @Test
    void staleConcurrentFindingMutationReturnsRefreshGuidance() {
        var response = handler.handleOptimisticConflict(
                new ObjectOptimisticLockingFailureException("SecurityFinding", 91L)
        );
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertTrue(String.valueOf(response.getBody().get("error")).contains("刷新"));
        assertFalse(String.valueOf(response.getBody().get("error")).contains("resumeEnvelope"));
    }

    @Test
    void ordinaryIoFailureIsNotSilentlyTreatedAsClientDisconnect() {
        var response = handler.handleIoException(new IOException("disk read failed"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(500, response.getBody().get("status"));
    }

    @Test
    void windowsClientAbortMessageIsIgnoredWithoutWritingAnotherResponse() {
        var response = handler.handleIoException(new IOException("你的主机中的软件中止了一个已建立的连接。"));
        assertNull(response);
    }
}
