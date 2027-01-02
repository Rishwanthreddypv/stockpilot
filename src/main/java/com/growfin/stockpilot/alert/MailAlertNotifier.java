
package com.growfin.stockpilot.alert;

import jakarta.mail.SendFailedException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

@Component
@Profile("!prod")
public class MailAlertNotifier implements AlertNotifier {

    private final JavaMailSender sender;
    private final AlertSettings settings;

    public MailAlertNotifier(
            JavaMailSender sender,
            AlertSettings settings) {

        this.sender = sender;
        this.settings = settings;
    }

    @Override
    public void send(Notification notification) {

        var message = new SimpleMailMessage();

        // UPDATED: Use the employee's login email locally.
        message.setFrom(
                notification.initiatorEmail() != null
                        ? notification.initiatorEmail()
                        : settings.from()
        );

        // Send to the selected ADMIN's email.
        message.setTo(notification.recipient());

        message.setSubject(
                "StockPilot low stock: " + notification.sku()
        );

        message.setText("""
                Low stock for %s (%s)
                Stock at alert: %d
                Reorder level: %d
                Suggested reorder quantity: %d
                Alert time: %s

                Check current inventory before ordering.
                """.formatted(
                notification.itemName(),
                notification.sku(),
                notification.onHand(),
                notification.reorderLevel(),
                notification.reorderQty(),
                notification.createdAt()
        ));

        try {
            sender.send(message);

        } catch (MailAuthenticationException
                 | MailParseException
                 | MailPreparationException failure) {

            throw new PermanentFailure(failure);

        } catch (MailSendException failure) {

            if (hasInvalidRecipient(failure)) {
                throw new PermanentFailure(failure);
            }

            throw failure;
        }
    }

    private boolean hasInvalidRecipient(
            MailSendException failure) {

        for (Exception messageFailure :
                failure.getMessageExceptions()) {

            for (Throwable cause = messageFailure;
                 cause != null;
                 cause = cause.getCause()) {

                if (cause instanceof SendFailedException rejected
                        && rejected.getInvalidAddresses() != null
                        && rejected.getInvalidAddresses().length > 0) {

                    return true;
                }
            }
        }

        return false;
    }
}
