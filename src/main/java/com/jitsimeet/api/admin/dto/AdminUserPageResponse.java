package com.jitsimeet.api.admin.dto;
import java.util.List;
public record AdminUserPageResponse(List<AdminUserResponse> users, long total, int page, int size) { }
