package dev.minesource.sourcechat;

import java.util.List;
import java.util.UUID;

/** Public integration API for SourceMail. All methods that mutate data must run on Paper's server thread. */
public final class SourceMailAPI {
    /** Immutable snapshot; callers cannot mutate persisted mailbox state. */
    public record Message(UUID id, UUID senderId, String sender, UUID recipientId, String recipient,
                          String subject, String body, long createdAt, boolean read) { }

    private final MailService service;

    SourceMailAPI(MailService service) {
        this.service = service;
    }

    /** Sends a text-only offline mail and returns false if validation, limits or persistence reject it. */
    public boolean send(UUID senderId, String senderName, UUID recipientId, String recipientName,
                        String subject, String body) {
        return service.sendFromApi(senderId, senderName, recipientId, recipientName, subject, body);
    }

    /** Number of unread messages for the recipient. */
    public long unreadCount(UUID recipientId) {
        return service.unreadCount(recipientId);
    }

    /** Immutable newest-first inbox snapshot. */
    public List<Message> inbox(UUID recipientId) {
        return service.apiInbox(recipientId);
    }
}
