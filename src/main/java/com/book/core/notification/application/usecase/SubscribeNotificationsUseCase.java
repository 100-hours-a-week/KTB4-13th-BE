package com.book.core.notification.application.usecase;

import com.book.core.notification.application.event.NotificationCreatedEvent;
import com.book.core.notification.application.event.NotificationStreamMessage;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class SubscribeNotificationsUseCase {
    private final ConcurrentHashMap<Long, Set<Consumer<NotificationStreamMessage>>> subscribers = new ConcurrentHashMap<>();

    public Runnable subscribe(final Long userId, final Consumer<NotificationStreamMessage> subscriber) {
        subscribers.compute(userId, (final Long key, final Set<Consumer<NotificationStreamMessage>> existing) -> {
            final Set<Consumer<NotificationStreamMessage>> listeners;
            if (existing == null) {
                listeners = ConcurrentHashMap.newKeySet();
            } else {
                listeners = existing;
            }
            listeners.add(subscriber);
            return listeners;
        });
        return () -> removeSubscriber(userId, subscriber);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void notifySubscribers(final NotificationCreatedEvent event) {
        final Set<Consumer<NotificationStreamMessage>> listeners = subscribers.get(event.userId());
        notifySubscribers(event.userId(), listeners, NotificationStreamMessage.notification(event.notificationId()));
    }

    private void notifySubscribers(
        final Long userId,
        final Set<Consumer<NotificationStreamMessage>> listeners,
        final NotificationStreamMessage message
    ) {
        if (listeners == null) {
            return;
        }
        for (final Consumer<NotificationStreamMessage> listener : listeners) {
            try {
                listener.accept(message);
            } catch (final RuntimeException exception) {
                removeSubscriber(userId, listener);
            }
        }
    }

    private void removeSubscriber(final Long userId, final Consumer<NotificationStreamMessage> subscriber) {
        subscribers.computeIfPresent(userId, (final Long key, final Set<Consumer<NotificationStreamMessage>> listeners) -> {
            listeners.remove(subscriber);
            if (listeners.isEmpty()) {
                return null;
            }
            return listeners;
        });
    }
}
