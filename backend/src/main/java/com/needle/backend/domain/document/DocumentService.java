package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.VersionSummary;
import com.needle.backend.global.PageResponse;

import com.needle.backend.domain.document.dto.*;
import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import com.needle.backend.domain.user.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentService {
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final DocumentFileValidator fileValidator;
    private final DepartmentRepository departments;

    @Transactional
    public DocumentResponse upload(MultipartFile file, Long userId) {
        return upload(file, userId, null, null);
    }

    @Transactional
    public DocumentResponse upload(MultipartFile file, Long userId, DocumentVisibility visibility, Long departmentId) {
        User user = actor(userId);
        requireWriter(user);
        DocumentVisibility selected = visibility == null
                ? (user.getRole() == Role.ADMIN ? DocumentVisibility.COMPANY : DocumentVisibility.DEPARTMENT) : visibility;
        Long scope = validateScope(user, selected, departmentId);
        ValidatedDocument validated = fileValidator.validate(file);
        Document document = new Document(validated.filename(), validated.content(), user);
        document.setInitialScope(selected, scope);
        document.setOriginalFile(validated.originalFile());
        documentRepository.save(document);
        documentRepository.snapshot(document);
        documentRepository.enqueue(document,"INDEX");
        return DocumentResponse.from(document, true);
    }

    public PageResponse<DocumentListItem> page(Long userId,int page,int size,String q) {
        User user=actor(userId);
        return documentRepository.page(user.getRole()==Role.ADMIN,user.getRole()==Role.MANAGER,DocumentPolicy.departmentId(user),page,size,q);
    }
    public List<DocumentSearchReference> searchPage(Long userId,long after) {
        User user=actor(userId);
        return documentRepository.searchPage(user.getRole()==Role.ADMIN,DocumentPolicy.departmentId(user),after);
    }

    public List<DocumentResponse> findAll(Long userId) {
        User user = actor(userId);
        List<DocumentResponse> responses = new ArrayList<>();
        for (Document document : documentRepository.findVisible(user.getRole() == Role.ADMIN, DocumentPolicy.departmentId(user))) {
            responses.add(DocumentResponse.from(document, DocumentPolicy.canManage(document, user)));
        }
        return responses;
    }

    public DocumentResponse findById(Long id, Long userId) {
        User user = actor(userId);
        Document document = find(id, false);
        DocumentPolicy.requireRead(document, user);
        return DocumentResponse.from(document, DocumentPolicy.canManage(document, user));
    }

    public List<DocumentSearchReference> searchReferences(Long userId) {
        User user = actor(userId);
        return documentRepository.findVisibleCompleted(user.getRole() == Role.ADMIN, DocumentPolicy.departmentId(user));
    }

    public void requireActiveUser(Long userId) {
        actor(userId);
    }

    @Transactional
    public DocumentResponse replace(Long id, Long userId, int expectedVersion, MultipartFile file) {
        User user = actor(userId);
        Document document = find(id, true);
        DocumentPolicy.requireManage(document, user);
        requireVersion(document, expectedVersion);
        ValidatedDocument validated = fileValidator.validate(file);
        documentRepository.snapshot(document);
        document.revise(validated.filename(), validated.content(), document.getVisibility(), document.getDepartmentId());
        document.setOriginalFile(validated.originalFile());
        documentRepository.snapshot(document);
        documentRepository.enqueue(document,"INDEX");
        return DocumentResponse.from(document, true);
    }

    @Transactional
    public DocumentResponse changeAccess(Long id, Long userId, DocumentAccessRequest request) {
        User user = actor(userId);
        Document document = find(id, true);
        DocumentPolicy.requireManage(document, user);
        requireVersion(document, request.expectedVersion());
        Long scope = validateScope(user, request.visibility(), request.departmentId());
        documentRepository.snapshot(document);
        document.revise(document.getFilename(), document.getContent(), request.visibility(), scope);
        documentRepository.snapshot(document);
        documentRepository.enqueue(document,"INDEX");
        return DocumentResponse.from(document, true);
    }

    @Transactional
    public void delete(Long id, Long userId, int expectedVersion) {
        User user = actor(userId);
        Document document = find(id, true);
        DocumentPolicy.requireManage(document, user);
        requireVersion(document, expectedVersion);
        documentRepository.snapshot(document);
        document.softDelete();
    }

    @Transactional
    public DocumentResponse requestIndex(Long id,Long userId) {
        User user=actor(userId); Document d=find(id,true); DocumentPolicy.requireManage(d,user);
        if(d.getIndexStatus()!=IndexStatus.COMPLETED) { documentRepository.enqueue(d,"INDEX"); d.markPending(); }
        return DocumentResponse.from(d,true);
    }
    public List<VersionSummary> history(Long id,Long userId,int page,int size) {
        User user=actor(userId); DocumentPolicy.requireRead(find(id,false),user);
        List<VersionSummary> result=new ArrayList<>();
        for(Object[] row:documentRepository.versions(id,page,size)) {
            if(canReadVersion(row,user)) result.add(new VersionSummary(((Number)row[0]).intValue(),(String)row[1]));
        }
        return result;
    }
    private boolean canReadVersion(Object[] row,User user) {
        return user.getRole()==Role.ADMIN || "COMPANY".equals(row[2]) || row[3]!=null && ((Number)row[3]).longValue()==java.util.Objects.requireNonNullElse(DocumentPolicy.departmentId(user),-1L);
    }
    @Transactional
    public DocumentResponse restore(Long id,Long userId,int version,int expectedVersion) {
        User user=actor(userId); Document d=find(id,true); DocumentPolicy.requireManage(d,user); requireVersion(d,expectedVersion);
        Object[] row=documentRepository.version(id,version);
        if(row==null || !canReadVersion(row,user)) throw new DocumentException(HttpStatus.NOT_FOUND,"VERSION_NOT_FOUND","버전을 찾을 수 없습니다.");
        documentRepository.snapshot(d);
        // 과거 본문을 복원하되 현재의 공개 범위는 유지한다.
        d.revise((String)row[1],(String)row[4],d.getVisibility(),d.getDepartmentId());
        d.setOriginalFile(row.length>5 && row[5]!=null?(byte[])row[5]:((String)row[4]).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        documentRepository.snapshot(d); documentRepository.enqueue(d,"INDEX");
        return DocumentResponse.from(d,true);
    }
    public record OriginalFile(String filename,byte[] bytes) {}
    public OriginalFile original(Long id,Long userId,int version) {
        User user=actor(userId); DocumentPolicy.requireRead(find(id,false),user);
        Object[] row=documentRepository.version(id,version);
        if(row==null || !canReadVersion(row,user)) throw new DocumentException(HttpStatus.NOT_FOUND,"VERSION_NOT_FOUND","버전을 찾을 수 없습니다.");
        byte[] bytes=row.length>5 && row[5]!=null?(byte[])row[5]:((String)row[4]).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return new OriginalFile((String)row[1],bytes);
    }

    public java.util.Map<String,Object> purgeStatus(Long id,Long userId) {
        if(actor(userId).getRole()!=Role.ADMIN) throw new DocumentException(HttpStatus.FORBIDDEN,"ADMIN_REQUIRED","관리자만 확인할 수 있습니다.");
        return documentRepository.purgeStatus(id);
    }
    @Transactional
    public void purge(Long id,Long userId,int expectedVersion) {
        User user=actor(userId);
        if(user.getRole()!=Role.ADMIN) throw new DocumentException(HttpStatus.FORBIDDEN,"ADMIN_REQUIRED","관리자만 영구 삭제할 수 있습니다.");
        Optional<Document> found=documentRepository.findByIdForUpdate(id);
        if(found.isEmpty()) throw new DocumentException(HttpStatus.NOT_FOUND,"DOCUMENT_NOT_FOUND","문서를 찾을 수 없습니다.");
        Document d=found.get(); requireVersion(d,expectedVersion);
        if(d.getDeletedAt()==null) throw new DocumentException(HttpStatus.CONFLICT,"DELETE_FIRST","먼저 문서를 삭제해주세요.");
        documentRepository.enqueue(d,"PURGE");
    }

    private User actor(Long id) {
        Optional<User> result = userRepository.findById(id);
        if (result.isEmpty() || result.get().getStatus() != AccountStatus.ACTIVE) {
            throw new DocumentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "다시 로그인해주세요.");
        }
        return result.get();
    }

    private Document find(Long id, boolean lock) {
        Optional<Document> result = lock ? documentRepository.findByIdForUpdate(id) : documentRepository.findById(id);
        if (result.isEmpty() || result.get().getDeletedAt() != null) {
            throw new DocumentException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "문서를 찾을 수 없습니다.");
        }
        return result.get();
    }

    private void requireWriter(User user) {
        if (user.getRole() != Role.ADMIN && user.getRole() != Role.MANAGER) {
            throw new DocumentException(HttpStatus.FORBIDDEN, "DOCUMENT_UPLOAD_FORBIDDEN", "매니저와 관리자만 등록할 수 있습니다.");
        }
    }

    private Long validateScope(User user, DocumentVisibility visibility, Long requested) {
        requireWriter(user);
        if (visibility == DocumentVisibility.COMPANY) {
            if (user.getRole() != Role.ADMIN) {
                throw new DocumentException(HttpStatus.FORBIDDEN, "DOCUMENT_SCOPE_FORBIDDEN", "관리자만 전사 문서를 등록할 수 있습니다.");
            }
            if (requested != null) {
                throw new DocumentException(HttpStatus.BAD_REQUEST, "INVALID_DEPARTMENT", "전사 공개 문서는 부서를 지정하지 않습니다.");
            }
            return null;
        }
        Long departmentId = requested == null ? DocumentPolicy.departmentId(user) : requested;
        if (departmentId == null) {
            throw new DocumentException(HttpStatus.BAD_REQUEST, "INVALID_DEPARTMENT", "실제 부서를 선택해주세요.");
        }
        if (user.getRole() != Role.ADMIN && !departmentId.equals(DocumentPolicy.departmentId(user))) {
            throw new DocumentException(HttpStatus.FORBIDDEN, "DOCUMENT_SCOPE_FORBIDDEN", "본인 부서만 지정할 수 있습니다.");
        }
        Optional<Department> department = departments.findById(departmentId);
        if (department.isEmpty() || "미배정".equals(department.get().getName())) {
            throw new DocumentException(HttpStatus.BAD_REQUEST, "INVALID_DEPARTMENT", "실제 부서를 선택해주세요.");
        }
        return departmentId;
    }

    private void requireVersion(Document document, int expected) {
        if (expected < 1 || document.getDocumentVersion() != expected) {
            throw new DocumentException(HttpStatus.CONFLICT, "DOCUMENT_VERSION_CONFLICT", "문서가 변경됐습니다. 새로고침 후 다시 시도해주세요.");
        }
    }
}
