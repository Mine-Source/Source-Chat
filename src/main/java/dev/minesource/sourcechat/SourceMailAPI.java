package dev.minesource.sourcechat;

import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Public integration API for SourceMail. All methods that mutate data must run on Paper's server thread. */
public final class SourceMailAPI {
    /** Immutable snapshot; callers cannot mutate persisted mailbox state. */
    public record Message(UUID id, UUID senderId, String sender, UUID recipientId, String recipient,
                          String subject, String body, long createdAt, boolean read, boolean hasAttachment) { }

    private final MailService service;

    SourceMailAPI(MailService service) {
        this.service = service;
    }

    /** Sends a text-only offline mail and returns false if validation, limits or persistence reject it. */
    public boolean send(UUID senderId, String senderName, UUID recipientId, String recipientName,
                        String subject, String body) {
        return service.sendFromApi(senderId, senderName, recipientId, recipientName, subject, body);
    }

    /**
     * Sends the item in the sender's main hand using the same crash-recoverable escrow as /mail attach.
     * Requires sourcechat.mail.use and sourcechat.mail.attach on the sender.
     */
    public boolean sendAttachment(Player sender, String recipientName, String subject, String body, ItemStack item) {
        return service.sendAttachmentFromApi(sender, recipientName, subject, body, item);
    }

    /**
     * Claims a message attachment for its recipient; requires an online player,
     * sourcechat.mail.use and the server thread.
     */
    public boolean claimAttachment(Player recipient, UUID mailId) {
        return service.claimAttachmentFromApi(recipient, mailId);
    }

    /**
     * Number of unread messages for the recipient. Must be called on the server thread.
     * Throws IllegalStateException when the mailbox is read-only or its snapshot is not trustworthy.
     */
    public long unreadCount(UUID recipientId) {
        return service.unreadCount(recipientId);
    }

    /**
     * Immutable newest-first inbox snapshot. Must be called on the server thread.
     * Throws IllegalStateException when the mailbox is read-only or its snapshot is not trustworthy.
     */
    public List<Message> inbox(UUID recipientId) {
        return service.apiInbox(recipientId);
    }
}
