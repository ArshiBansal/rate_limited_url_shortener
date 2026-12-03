package com.example.shortener.config;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

final class TrustedProxyClientIpResolver {
    private final List<CidrBlock> trustedProxies;

    TrustedProxyClientIpResolver(String trustedProxyConfig) {
        this.trustedProxies = new ArrayList<>();
        if (trustedProxyConfig == null || trustedProxyConfig.isBlank()) {
            return;
        }
        for (String entry : trustedProxyConfig.split(",")) {
            String value = entry.trim();
            if (!value.isEmpty()) {
                trustedProxies.add(CidrBlock.parse(value));
            }
        }
    }

    String resolve(HttpServletRequest request) {
        String remoteAddress = request.getRemoteAddr();
        if (remoteAddress == null) {
            return "unknown";
        }
        InetAddress peer = parseAddress(remoteAddress);
        if (peer == null || !isTrusted(peer)) {
            return remoteAddress;
        }

        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor == null || forwardedFor.isBlank()) {
            return remoteAddress;
        }
        String[] forwardedAddresses = forwardedFor.split(",", -1);
        List<InetAddress> chain = new ArrayList<>(forwardedAddresses.length);
        for (String value : forwardedAddresses) {
            InetAddress address = parseAddress(value.trim());
            if (address == null) {
                return remoteAddress;
            }
            chain.add(address);
        }

        InetAddress client = peer;
        for (int index = chain.size() - 1; index >= 0 && isTrusted(client); index--) {
            client = chain.get(index);
        }
        return client.getHostAddress();
    }

    private boolean isTrusted(InetAddress address) {
        return trustedProxies.stream().anyMatch(cidr -> cidr.contains(address));
    }

    private static InetAddress parseAddress(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            if (value.indexOf(':') >= 0) {
                if (!value.matches("[0-9A-Fa-f:.]+")) {
                    return null;
                }
                InetAddress address = InetAddress.getByName(value);
                return address.getAddress().length == 16 ? address : null;
            }

            String[] octets = value.split("\\.", -1);
            if (octets.length != 4) {
                return null;
            }
            byte[] address = new byte[4];
            for (int index = 0; index < octets.length; index++) {
                if (!octets[index].matches("\\d{1,3}")) {
                    return null;
                }
                int octet = Integer.parseInt(octets[index]);
                if (octet > 255) {
                    return null;
                }
                address[index] = (byte) octet;
            }
            return InetAddress.getByAddress(address);
        } catch (UnknownHostException | NumberFormatException exception) {
            return null;
        }
    }

    private record CidrBlock(byte[] network, int prefixLength) {
        private static CidrBlock parse(String value) {
            String[] parts = value.split("/", -1);
            if (parts.length > 2) {
                throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + value);
            }
            InetAddress networkAddress = parseAddress(parts[0]);
            if (networkAddress == null) {
                throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + value);
            }
            int maxPrefixLength = networkAddress.getAddress().length * 8;
            int prefixLength = maxPrefixLength;
            if (parts.length == 2) {
                try {
                    prefixLength = Integer.parseInt(parts[1]);
                } catch (NumberFormatException exception) {
                    throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + value, exception);
                }
            }
            if (prefixLength < 0 || prefixLength > maxPrefixLength) {
                throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + value);
            }
            return new CidrBlock(networkAddress.getAddress(), prefixLength);
        }

        private boolean contains(InetAddress address) {
            byte[] candidate = address.getAddress();
            if (candidate.length != network.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int index = 0; index < fullBytes; index++) {
                if (network[index] != candidate[index]) {
                    return false;
                }
            }
            if (remainingBits == 0) {
                return true;
            }
            int mask = 0xff << (8 - remainingBits);
            return ((network[fullBytes] & 0xff) & mask) == ((candidate[fullBytes] & 0xff) & mask);
        }
    }
}
