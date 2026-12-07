package dev.minesource.sourcechat;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired synchronously after a SourceMail message has been durably stored. */
public final class SourceMailReceivedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID senderId;
    private final String sender;
    private final UUID recipientId;
    private final String recipient;
    private final String subject;
    private final boolean hasAttachment;

    public SourceMailReceivedEvent(UUID senderId, String sender, UUID recipientId, String recipient, String subject, boolean hasAttachment) {
        this.senderId = senderId;
        this.sender = sender;
        this.recipientId = recipientId;
        this.recipient = recipient;
        this.subject = subject;
        this.hasAttachment = hasAttachment;
    }

    public UUID senderId() { return senderId; }
    public String sender() { return sender; }
    public UUID recipientId() { return recipientId; }
    public String recipient() { return recipient; }
    public String subject() { return subject; }
    public boolean hasAttachment() { return hasAttachment; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
