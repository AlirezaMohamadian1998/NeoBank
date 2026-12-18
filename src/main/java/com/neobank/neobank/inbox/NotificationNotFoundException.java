package com.neobank.neobank.inbox;

import com.neobank.neobank.shared.exception.ApiException;
import org.springframework.http.HttpStatus;

public class NotificationNotFoundException extends ApiException {

    public NotificationNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "Notification not found", message);
    }
}
