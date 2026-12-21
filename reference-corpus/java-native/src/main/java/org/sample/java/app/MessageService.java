package org.sample.java.app;

import org.sample.java.core.Formatter;

public class MessageService extends BaseService implements Formatter {
    private final String prefix;

    public MessageService(String prefix) {
        super("MessageService");
        this.prefix = prefix;
    }

    @Override
    public String format(String input) {
        return new Envelope(prefix, input).render();
    }

    public static class Envelope {
        private final String header;
        private final String body;

        public Envelope(String header, String body) {
            this.header = header;
            this.body = body;
        }

        public String render() {
            return header + ": " + body;
        }
    }
}

class BaseService {
    protected final String serviceName;
    BaseService(String serviceName) { this.serviceName = serviceName; }
}
