package com.example.learnweave.common;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;

public class RequestIdLogFilter extends Filter<ILoggingEvent> {
    @Override
    public FilterReply decide(ILoggingEvent event) {
        String requestId = event.getMDCPropertyMap().get("requestId");
        return requestId == null || requestId.isBlank()
                ? FilterReply.DENY
                : FilterReply.NEUTRAL;
    }
}