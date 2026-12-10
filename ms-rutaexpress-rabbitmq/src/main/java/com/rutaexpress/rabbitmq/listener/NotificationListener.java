package com.rutaexpress.rabbitmq.listener;

import com.rabbitmq.client.Channel;
import com.rutaexpress.rabbitmq.dto.EventEnvelope;
import com.rutaexpress.rabbitmq.service.RabbitMQEventConsumerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Consumidor del dominio de Notificaciones al Cliente (Cola: q.cmd.notify).
 * Procesa envíos de alertas por correo/SMS ante entregas o cancelaciones con ACK/NACK manual hacia q.cmd.notify.dlq.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class NotificationListener {

    private final RabbitMQEventConsumerService consumerService;

    @Value("${rabbitmq.queues.notify:q.cmd.notify}")
    private String notifyQueueName;

    @RabbitListener(id = "notification-listener", queues = "${rabbitmq.queues.notify:q.cmd.notify}")
    public void consumeNotification(
            EventEnvelope envelope,
            Channel channel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            if (envelope == null || envelope.getPayload() == null) {
                throw new IllegalArgumentException("Envelope o payload nulo en notificación al cliente");
            }

            if (envelope.isSimulateFailure()) {
                throw new RuntimeException("Fallo simulado de servidor SMTP/notificaciones para demostrar desvío a DLQ");
            }

            if (consumerService.isDuplicateEvent(envelope.getEventId())) {
                log.info("[NotificationListener] Notificación duplicada ignorada por idempotencia (eventId={})", envelope.getEventId());
                channel.basicAck(deliveryTag, false);
                return;
            }

            log.info("[NotificationListener] Notificación enviada al cliente para tracking={} (estado={})",
                    envelope.getPayload().getTrackingNumber(), envelope.getPayload().getNewStatus());

            consumerService.recordProcessedEvent(notifyQueueName, envelope);
            channel.basicAck(deliveryTag, false);

        } catch (Exception ex) {
            log.error("[NotificationListener -> DLX] Error procesando mensaje en '{}': {}. Rechazando con basicNack (requeue=false)",
                    notifyQueueName, ex.getMessage());
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
