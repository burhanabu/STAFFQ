package com.officehelp.staff;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

/**
 * Thin wrapper around a free public MQTT broker.
 * No account/signup needed. Used only to let the two phones find each
 * other and exchange small messages - works over any internet connection.
 */
public class MqttManager {

    // Free public broker - no account needed. Swap for your own if you want
    // more reliability later (e.g. a cheap private broker).
    private static final String BROKER_URL = "tcp://broker.hivemq.com:1883";

    private MqttClient client;

    public interface MessageListener {
        void onMessage(String topic, byte[] payload);
    }

    public void connect(String clientId, final MessageListener listener) throws Exception {
        client = new MqttClient(BROKER_URL, clientId, new MemoryPersistence());
        MqttConnectOptions opts = new MqttConnectOptions();
        opts.setCleanSession(true);
        opts.setAutomaticReconnect(true);
        opts.setConnectionTimeout(10);
        opts.setKeepAliveInterval(30);

        client.setCallback(new org.eclipse.paho.client.mqttv3.MqttCallback() {
            @Override public void connectionLost(Throwable cause) { }

            @Override public void messageArrived(String topic, MqttMessage message) {
                if (listener != null) {
                    listener.onMessage(topic, message.getPayload());
                }
            }

            @Override public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) { }
        });

        client.connect(opts);
    }

    public void subscribe(String topic) throws Exception {
        if (client != null && client.isConnected()) {
            client.subscribe(topic, 0);
        }
    }

    public void publish(String topic, byte[] payload) {
        if (client != null && client.isConnected()) {
            try {
                MqttMessage msg = new MqttMessage(payload);
                msg.setQos(0);
                client.publish(topic, msg);
            } catch (Exception ignored) { }
        }
    }

    public void disconnect() {
        try {
            if (client != null) {
                client.disconnect();
                client.close();
            }
        } catch (Exception ignored) { }
    }
}
