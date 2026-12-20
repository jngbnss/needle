package com.needle.backend.domain.document.dto;
import com.needle.backend.domain.document.*;
public record DocumentListItem(Long id, String filename, String preview, int documentVersion,
 IndexStatus indexStatus, String indexErrorCode, DocumentVisibility visibility, Long departmentId, boolean canManage) {}
