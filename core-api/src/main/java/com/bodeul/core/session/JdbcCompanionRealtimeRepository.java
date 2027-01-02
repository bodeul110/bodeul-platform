package com.bodeul.core.session;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.session.CompanionRealtimeRepository.AttachmentMutation;
import com.bodeul.core.session.CompanionRealtimeRepository.AttachmentRecord;
import com.bodeul.core.session.CompanionRealtimeRepository.ChatMessageRecord;
import com.bodeul.core.session.CompanionRealtimeRepository.LocationMutation;
import com.bodeul.core.session.CompanionRealtimeRepository.LocationRecord;
import com.bodeul.core.session.CompanionRealtimeRepository.MessageMutation;
import com.bodeul.core.session.CompanionRealtimeRepository.MessageSaveResult;
import com.bodeul.core.session.CompanionRealtimeRepository.ReadReceiptRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("database")
class JdbcCompanionRealtimeRepository implements CompanionRealtimeRepository, ChatActivitySource {

    private static final String MESSAGE_SELECT = """
            select
                id,
                companion_session_id,
                client_message_id,
                sender_user_id,
                sender_role,
                body,
                sent_at
            from bodeul.companion_chat_messages
            """;

    private static final String ATTACHMENT_SELECT = """
            select
                id,
                chat_message_id,
                storage_path,
                file_name,
                content_type,
                size_bytes
            from bodeul.companion_chat_attachments
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    JdbcCompanionRealtimeRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean hasLeftChat(UUID sessionId, UUID userId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (select 1 from bodeul.companion_chat_read_receipts
                  where companion_session_id = :id and user_id = :viewer and left_at is not null)
                """, java.util.Map.of("id", sessionId, "viewer", userId), Boolean.class));
    }

    @Override
    public boolean leaveCompletedChat(UUID sessionId, UUID userId) {
        var params = java.util.Map.of("id", sessionId, "viewer", userId);
        int written = jdbcTemplate.update("""
                insert into bodeul.companion_chat_read_receipts as r
                    (companion_session_id, user_id, last_read_at, left_at)
                select s.id, :viewer, now(), now()
                  from bodeul.companion_sessions s
                  join bodeul.appointment_requests a on a.id = s.appointment_request_id
                 where s.id = :id and a.patient_user_id = :viewer
                   and s.current_status = 'COMPLETED' and a.status = 'COMPLETED'
                on conflict (companion_session_id, user_id) do update
                   set left_at = excluded.left_at, updated_at = now()
                 where r.left_at is null
                """, params);
        return written == 1 || hasLeftChat(sessionId, userId);
    }

    @Override
    public List<ChatActivitySource.Room> listChatActivity(UUID userId, AppUserRole role, boolean includePreview) {
        String column = switch (role) {
            case PATIENT -> "patient_user_id";
            case GUARDIAN -> "guardian_user_id";
            case MANAGER -> "manager_user_id";
            default -> throw CompanionSessionException.permissionDenied();
        };
        // 예약 목록과 같은 범위에서 조회한다. 읽음 위치는 상세의 읽음 처리와 같은 (시각, ID) 순서다.
        String sql = """
                with recent as (
                    select id, firestore_id, patient_user_id, guardian_user_id, manager_user_id, status
                    from bodeul.appointment_requests
                    where %s = :viewer
                    order by appointment_at desc, created_at desc limit 100
                )
                select a.id, a.firestore_id, a.patient_user_id, a.guardian_user_id, s.manager_user_id,
                       (s.care_ended_at is not null or s.current_status in ('CARE_ENDED','COMPLETED')
                        or a.status = 'COMPLETED') as ended,
                       latest.sent_at, latest.preview,
                       (select count(*) from (
                           select 1 from bodeul.companion_chat_messages m
                           where m.companion_session_id = s.id and m.sender_user_id <> :viewer
                             and m.deleted_at is null
                             and (m.expires_at is null or m.expires_at > now() or m.legal_hold_until > now())
                             and (r.user_id is null or (m.sent_at, m.id) > (cursor_message.sent_at, cursor_message.id)
                                  or (cursor_message.id is null and m.sent_at > r.last_read_at))
                           limit :countLimit
                       ) unread_messages) as unread_count
                from recent a
                join bodeul.companion_sessions s on s.appointment_request_id = a.id
                left join bodeul.companion_chat_read_receipts r
                  on r.companion_session_id = s.id and r.user_id = :viewer
                left join bodeul.companion_chat_messages cursor_message
                  on cursor_message.companion_session_id = s.id and cursor_message.id = r.last_read_message_id
                left join lateral (
                    select sent_at, case when :preview then left(m.body, 64) end as preview
                    from bodeul.companion_chat_messages m
                    where m.companion_session_id = s.id and m.deleted_at is null
                      and (m.expires_at is null or m.expires_at > now() or m.legal_hold_until > now())
                    order by sent_at desc, id desc limit 1
                ) latest on true
                where a.status in ('MATCHED','IN_PROGRESS','COMPLETED') and s.current_status <> 'CANCELED'
                  and r.left_at is null
                  and (not :manager or s.manager_user_id = a.manager_user_id)
                """.formatted(column);
        // 기존 앱은 한 건만 확인하고 새 앱도 99+ 표시에 필요한 범위까지만 센다.
        var parameters = new MapSqlParameterSource("viewer", userId).addValue("manager", role == AppUserRole.MANAGER)
                .addValue("preview", includePreview).addValue("countLimit", includePreview ? 100 : 1);
        return jdbcTemplate.query(sql, parameters, (rs, row) -> {
            Timestamp last = rs.getTimestamp("sent_at");
            return new ChatActivitySource.Room(rs.getObject("id", UUID.class), rs.getString("firestore_id"),
                    rs.getObject("patient_user_id", UUID.class), rs.getObject("guardian_user_id", UUID.class),
                    rs.getObject("manager_user_id", UUID.class), rs.getBoolean("ended"),
                    last == null ? null : last.toInstant(), rs.getInt("unread_count"), rs.getString("preview"));
        });
    }

    @Override
    public List<ChatMessageRecord> findRecentMessages(UUID sessionId, int limit) {
        List<ChatMessageRecord> messages = new ArrayList<>(jdbcTemplate.query(
                MESSAGE_SELECT + """
                        where companion_session_id = :sessionId
                          and deleted_at is null
                          and (
                            expires_at is null
                            or expires_at > now()
                            or legal_hold_until > now()
                          )
                        order by sent_at desc, id desc
                        limit :limit
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("limit", limit),
                (resultSet, rowNumber) -> mapMessage(resultSet, List.of())));
        Collections.reverse(messages);
        return attachFiles(messages);
    }

    @Override
    public List<ReadReceiptRecord> findReadReceipts(UUID sessionId) {
        return jdbcTemplate.query(
                """
                        select companion_session_id, user_id, last_read_message_id, last_read_at
                        from bodeul.companion_chat_read_receipts
                        where companion_session_id = :sessionId
                        order by user_id
                        """,
                new MapSqlParameterSource("sessionId", sessionId),
                (resultSet, rowNumber) -> mapReadReceipt(resultSet));
    }

    @Override
    public List<LocationRecord> findRecentLocations(UUID sessionId, int limit) {
        List<LocationRecord> locations = new ArrayList<>(jdbcTemplate.query(
                """
                        select
                            id,
                            companion_session_id,
                            client_location_id,
                            manager_user_id,
                            latitude,
                            longitude,
                            captured_at
                        from bodeul.companion_session_locations
                        where companion_session_id = :sessionId
                          and deleted_at is null
                        order by captured_at desc, id desc
                        limit :limit
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("limit", limit),
                (resultSet, rowNumber) -> mapLocation(resultSet)));
        Collections.reverse(locations);
        return locations;
    }

    @Override
    public Optional<AttachmentRecord> findAttachment(UUID sessionId, UUID attachmentId) {
        List<AttachmentRecord> attachments = jdbcTemplate.query(
                """
                        select
                            attachment.id,
                            attachment.chat_message_id,
                            attachment.storage_path,
                            attachment.file_name,
                            attachment.content_type,
                            attachment.size_bytes
                        from bodeul.companion_chat_attachments attachment
                        join bodeul.companion_chat_messages message
                          on message.id = attachment.chat_message_id
                        where attachment.id = :attachmentId
                          and message.companion_session_id = :sessionId
                          and message.deleted_at is null
                          and attachment.deleted_at is null
                          and attachment.status = 'ACTIVE'
                          and (
                            attachment.expires_at is null
                            or attachment.expires_at > now()
                            or attachment.legal_hold_until > now()
                          )
                        limit 1
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("attachmentId", attachmentId),
                (resultSet, rowNumber) -> mapAttachment(resultSet));
        return attachments.stream().findFirst();
    }

    @Override
    public MessageSaveResult saveMessage(MessageMutation mutation) {
        List<UUID> insertedIds = jdbcTemplate.query(
                """
                        insert into bodeul.companion_chat_messages (
                            companion_session_id,
                            client_message_id,
                            sender_user_id,
                            sender_role,
                            body,
                            sent_at
                        ) values (
                            :sessionId,
                            :clientMessageId,
                            :senderUserId,
                            :senderRole,
                            :body,
                            now()
                        )
                        on conflict (companion_session_id, client_message_id) do nothing
                        returning id
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", mutation.sessionId())
                        .addValue("clientMessageId", mutation.clientMessageId())
                        .addValue("senderUserId", mutation.senderUserId())
                        .addValue("senderRole", mutation.senderRole())
                        .addValue("body", mutation.body()),
                (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class));
        boolean created = !insertedIds.isEmpty();
        if (created) {
            UUID messageId = insertedIds.getFirst();
            for (AttachmentMutation attachment : mutation.attachments()) {
                insertAttachment(messageId, attachment);
            }
        }
        ChatMessageRecord message = findMessageByClientId(
                mutation.sessionId(),
                mutation.clientMessageId()).orElseThrow(() -> new DataRetrievalFailureException(
                        "저장된 동행 채팅 메시지를 다시 조회하지 못했습니다."));
        return new MessageSaveResult(message, created);
    }

    @Override
    public Optional<ReadReceiptRecord> upsertReadReceipt(
            UUID sessionId,
            UUID userId,
            UUID lastReadMessageId) {
        List<ReadReceiptRecord> receipts = jdbcTemplate.query(
                """
                        with target_message as (
                            select id, sent_at
                            from bodeul.companion_chat_messages
                            where companion_session_id = :sessionId
                              and id = :lastReadMessageId
                              and deleted_at is null
                        ), upserted as (
                            insert into bodeul.companion_chat_read_receipts (
                                companion_session_id,
                                user_id,
                                last_read_message_id,
                                last_read_at
                            )
                            select :sessionId, :userId, target.id, now()
                            from target_message target
                            on conflict (companion_session_id, user_id) do update
                            set last_read_message_id = excluded.last_read_message_id,
                                last_read_at = excluded.last_read_at,
                                updated_at = now()
                            where companion_chat_read_receipts.left_at is null
                              and (companion_chat_read_receipts.last_read_message_id is null
                               or exists (
                                   select 1
                                   from target_message target
                                   join bodeul.companion_chat_messages previous
                                     on previous.companion_session_id = :sessionId
                                    and previous.id = companion_chat_read_receipts.last_read_message_id
                                   where (target.sent_at, target.id) >= (previous.sent_at, previous.id)
                               ))
                            returning companion_session_id, user_id, last_read_message_id, last_read_at
                        )
                        select companion_session_id, user_id, last_read_message_id, last_read_at
                        from upserted
                        union all
                        select companion_session_id, user_id, last_read_message_id, last_read_at
                        from bodeul.companion_chat_read_receipts
                        where companion_session_id = :sessionId
                          and user_id = :userId
                          and left_at is null
                          and exists (select 1 from target_message)
                          and not exists (select 1 from upserted)
                        limit 1
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("userId", userId)
                        .addValue("lastReadMessageId", lastReadMessageId),
                (resultSet, rowNumber) -> mapReadReceipt(resultSet));
        return receipts.stream().findFirst();
    }

    @Override
    public Optional<LocationRecord> saveLocation(LocationMutation mutation) {
        List<UUID> ids = jdbcTemplate.query(
                """
                        select bodeul.record_companion_location(
                            :sessionId,
                            :clientLocationId,
                            :managerUserId,
                            :latitude,
                            :longitude,
                            :capturedAt
                        ) as id
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", mutation.sessionId())
                        .addValue("clientLocationId", mutation.clientLocationId())
                        .addValue("managerUserId", mutation.managerUserId())
                        .addValue("latitude", mutation.latitude())
                        .addValue("longitude", mutation.longitude())
                        .addValue("capturedAt", Timestamp.from(mutation.capturedAt())),
                (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class));
        if (ids.isEmpty() || ids.getFirst() == null) {
            return Optional.empty();
        }
        List<LocationRecord> locations = jdbcTemplate.query(
                """
                        select
                            id,
                            companion_session_id,
                            client_location_id,
                            manager_user_id,
                            latitude,
                            longitude,
                            captured_at
                        from bodeul.companion_session_locations
                        where id = :id
                          and companion_session_id = :sessionId
                          and deleted_at is null
                        limit 1
                        """,
                new MapSqlParameterSource()
                        .addValue("id", ids.getFirst())
                        .addValue("sessionId", mutation.sessionId()),
                (resultSet, rowNumber) -> mapLocation(resultSet));
        return locations.stream().findFirst();
    }

    private void insertAttachment(UUID messageId, AttachmentMutation attachment) {
        jdbcTemplate.update(
                """
                        insert into bodeul.companion_chat_attachments (
                            chat_message_id,
                            storage_path,
                            file_name,
                            content_type,
                            size_bytes
                        ) values (
                            :messageId,
                            :storagePath,
                            :fileName,
                            :contentType,
                            :sizeBytes
                        )
                        """,
                new MapSqlParameterSource()
                        .addValue("messageId", messageId)
                        .addValue("storagePath", attachment.storagePath())
                        .addValue("fileName", attachment.fileName())
                        .addValue("contentType", attachment.contentType())
                        .addValue("sizeBytes", attachment.sizeBytes()));
    }

    private Optional<ChatMessageRecord> findMessageByClientId(
            UUID sessionId,
            UUID clientMessageId) {
        List<ChatMessageRecord> messages = jdbcTemplate.query(
                MESSAGE_SELECT + """
                        where companion_session_id = :sessionId
                          and client_message_id = :clientMessageId
                          and deleted_at is null
                        limit 1
                        """,
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("clientMessageId", clientMessageId),
                (resultSet, rowNumber) -> mapMessage(resultSet, List.of()));
        return attachFiles(messages).stream().findFirst();
    }

    private List<ChatMessageRecord> attachFiles(List<ChatMessageRecord> messages) {
        if (messages.isEmpty()) {
            return List.of();
        }
        List<UUID> messageIds = messages.stream().map(ChatMessageRecord::id).toList();
        List<AttachmentRecord> attachments = jdbcTemplate.query(
                ATTACHMENT_SELECT + """
                        where chat_message_id in (:messageIds)
                          and deleted_at is null
                          and status = 'ACTIVE'
                          and (
                            expires_at is null
                            or expires_at > now()
                            or legal_hold_until > now()
                          )
                        order by created_at, id
                        """,
                new MapSqlParameterSource("messageIds", messageIds),
                (resultSet, rowNumber) -> mapAttachment(resultSet));
        Map<UUID, List<AttachmentRecord>> grouped = new LinkedHashMap<>();
        for (AttachmentRecord attachment : attachments) {
            grouped.computeIfAbsent(attachment.chatMessageId(), ignored -> new ArrayList<>())
                    .add(attachment);
        }
        return messages.stream()
                .map(message -> new ChatMessageRecord(
                        message.id(),
                        message.sessionId(),
                        message.clientMessageId(),
                        message.senderUserId(),
                        message.senderRole(),
                        message.body(),
                        message.sentAt(),
                        List.copyOf(grouped.getOrDefault(message.id(), List.of()))))
                .toList();
    }

    private static ChatMessageRecord mapMessage(
            ResultSet resultSet,
            List<AttachmentRecord> attachments) throws SQLException {
        return new ChatMessageRecord(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("companion_session_id", UUID.class),
                resultSet.getObject("client_message_id", UUID.class),
                resultSet.getObject("sender_user_id", UUID.class),
                resultSet.getString("sender_role"),
                resultSet.getString("body"),
                resultSet.getTimestamp("sent_at").toInstant(),
                attachments);
    }

    private static AttachmentRecord mapAttachment(ResultSet resultSet) throws SQLException {
        return new AttachmentRecord(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("chat_message_id", UUID.class),
                resultSet.getString("storage_path"),
                resultSet.getString("file_name"),
                resultSet.getString("content_type"),
                resultSet.getLong("size_bytes"));
    }

    private static ReadReceiptRecord mapReadReceipt(ResultSet resultSet) throws SQLException {
        return new ReadReceiptRecord(
                resultSet.getObject("companion_session_id", UUID.class),
                resultSet.getObject("user_id", UUID.class),
                resultSet.getObject("last_read_message_id", UUID.class),
                resultSet.getTimestamp("last_read_at").toInstant());
    }

    private static LocationRecord mapLocation(ResultSet resultSet) throws SQLException {
        return new LocationRecord(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("companion_session_id", UUID.class),
                resultSet.getObject("client_location_id", UUID.class),
                resultSet.getObject("manager_user_id", UUID.class),
                resultSet.getDouble("latitude"),
                resultSet.getDouble("longitude"),
                resultSet.getTimestamp("captured_at").toInstant());
    }
}
