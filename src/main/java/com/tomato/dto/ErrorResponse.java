package com.tomato.dto;

import java.util.List;

public record ErrorResponse(ErrorBody error) {

    public record ErrorBody(String code, String message, List<FieldProblem> details) {
    }

    public record FieldProblem(String field, String message) {
    }

    public static ErrorResponse of(String code, String message) {
        return new ErrorResponse(new ErrorBody(code, message, List.of()));
    }

    public static ErrorResponse of(String code, String message, List<FieldProblem> details) {
        return new ErrorResponse(new ErrorBody(code, message, details));
    }
}