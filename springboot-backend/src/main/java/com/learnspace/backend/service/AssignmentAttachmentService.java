package com.learnspace.backend.service;

import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.security.AccountPrincipal;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AssignmentAttachmentService {
    private static final int LIMIT = 5 * 1024 * 1024;
    private final AssignmentWorkService work;
    private final PrivateObjectStorage storage;
    private final ObjectProvider<JdbcTemplate> database;

    public AssignmentAttachmentService(AssignmentWorkService work, PrivateObjectStorage storage, ObjectProvider<JdbcTemplate> database) {
        this.work = work;
        this.storage = storage;
        this.database = database;
    }

    public record Attachment(String type, byte[] bytes) {}
    private record Reference(UUID key, String type, int size) {}

    @Transactional
    public void submit(AccountPrincipal student, long assignment, String text, MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > LIMIT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Supply an attachment of up to 5 MiB.");
        }
        byte[] bytes = file.getBytes();
        String type = type(bytes);
        work.submit(student, assignment, text);
        UUID key = UUID.randomUUID();
        jdbc().update("""
                INSERT INTO assignment_attachments (assignment_id, student_id, object_key, media_type, size_bytes)
                VALUES (?, ?, ?, ?, ?)
                """, assignment, student.id(), key, type, bytes.length);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                try {
                    storage.delete(key);
                } catch (RuntimeException exception) {
                    LoggerFactory.getLogger(AssignmentAttachmentService.class)
                            .warn("Private storage rollback cleanup could not be confirmed for object {}", key);
                }
            }
        });
        storage.put(key, type, bytes);
    }

    public Attachment download(AccountPrincipal account, long assignment, int student) {
        if (!"student".equals(account.role())) work.staffAssignment(account, assignment);
        else if (student != account.id()) throw missing();
        Reference ref = jdbc().query("""
                SELECT object_key, media_type, size_bytes FROM assignment_attachments
                WHERE assignment_id = ? AND student_id = ?
                """, (row, index) -> new Reference(row.getObject("object_key", UUID.class),
                row.getString("media_type"), row.getInt("size_bytes")), assignment, student)
                .stream().findFirst().orElseThrow(AssignmentAttachmentService::missing);
        return new Attachment(ref.type(), storage.get(ref.key(), ref.size()));
    }

    private static String type(byte[] bytes) {
        if (bytes.length >= 8 && java.util.Arrays.equals(bytes, 0, 8,
                new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10}, 0, 8)) return "image/png";
        if (bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D'
                && bytes[3] == 'F' && bytes[4] == '-') return "application/pdf";
        if (bytes.length >= 3 && bytes[0] == (byte) 255 && bytes[1] == (byte) 216 && bytes[2] == (byte) 255) {
            return "image/jpeg";
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "Only PDF, PNG and JPEG attachments are accepted.");
    }

    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "Attachment not found.");
    }

    private JdbcTemplate jdbc() {
        JdbcTemplate jdbc = database.getIfAvailable();
        if (jdbc == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Assessment database is unavailable.");
        }
        return jdbc;
    }
}
