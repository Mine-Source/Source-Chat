package dev.minesource.sourcechat;

/** Shared factories for common typed message payloads. */
final class MessageRequests {

    private MessageRequests() {
    }

    /** Trusted time markup is limited to the server's configured duration display; reason is always plain data. */
    static MessageRequest muted(String time, String reason) {
        return MessageRequest.prefixed("muted")
                .with(MessageRequest.Argument.trustedMarkup("time", time))
                .with(MessageRequest.Argument.untrustedText("reason", reason));
    }
}
