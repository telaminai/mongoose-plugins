/*
 * SPDX-FileCopyrightText: Copyright (c) 2025 gregory higgins.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package com.telamin.mongoose.plugin.connector.multicast;

import com.telamin.fluxtion.runtime.lifecycle.Lifecycle;
import com.telamin.fluxtion.runtime.output.AbstractMessageSink;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.log4j.Log4j2;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;

@Log4j2
public class MulticastMessageSink extends AbstractMessageSink<Object> implements Lifecycle {

    @Getter
    @Setter
    private String multicastGroup = "224.0.0.1";
    @Getter
    @Setter
    private int multicastPort = 4446;
    @Getter
    @Setter
    private String networkInterfaceName;
    @Getter
    @Setter
    boolean useLoopbackInterface = false;

    private InetAddress groupAddr;
    private DatagramSocket socket;
    @Getter
    private NetworkInterface netIf;

    @Override
    public void init() {
        try {
            groupAddr = InetAddress.getByName(multicastGroup);
            if (!groupAddr.isMulticastAddress()) {
                throw new IllegalArgumentException("Address is not multicast: " + multicastGroup);
            }
            if (networkInterfaceName != null && !networkInterfaceName.isEmpty()) {
                netIf = NetworkInterface.getByName(networkInterfaceName);
                if (netIf == null) {
                    log.warn("Network interface '{}' not found, default will be used", networkInterfaceName);
                }
            }

            // DatagramSocket is fine for sending to a multicast address.
            socket = new DatagramSocket();
            if (useLoopbackInterface) {
                netIf = NetworkHelper.getLoopbackInterface();
            } else if (netIf != null) {
                try {
                    socket.setOption(StandardSocketOptions.IP_MULTICAST_IF, netIf);
                } catch (Exception e) {
                    log.debug("Could not set multicast interface option on DatagramSocket: {}", e.getMessage());
                }
            }
            log.info("MulticastMessageSink initialised group:{} port:{} iface:{}", multicastGroup, multicastPort, networkInterfaceName);
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialise MulticastMessageSink", e);
        }
    }

    @Override
    protected void sendToSink(Object value) {
        try {
            byte[] payload;
            if (value instanceof byte[] bytes) {
                payload = bytes;
            } else {
                // Default to UTF-8 encoding of toString()
                payload = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
            }
            DatagramPacket packet = new DatagramPacket(payload, payload.length, groupAddr, multicastPort);
            socket.send(packet);
            log.trace("Multicast sink published {} bytes", payload.length);
        } catch (IOException e) {
            log.error("Error sending multicast packet", e);
        }
    }

    @Override
    public void tearDown() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (Exception e) {
            // ignore
        }
    }
}
