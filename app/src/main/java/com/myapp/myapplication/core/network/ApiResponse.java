package com.myapp.myapplication.core.network;

/**
 * Standard envelope returned by all FastAPI /api/v1 endpoints.
 */
public class ApiResponse<T> {
    public int code;
    public String message;
    public T data;
}
