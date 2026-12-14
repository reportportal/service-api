/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.infrastructure.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import javax.net.SocketFactory;

/**
 * A plain socket factory whose sockets resolve and validate the target host through
 * {@link OutboundAddressGuard} at connect time, and connect to the address that was validated.
 *
 * <p>Checking a host name once and handing the name to a client that resolves it again leaves a
 * window: the DNS answer may change in between (DNS rebinding). Jakarta Mail creates an unconnected
 * socket from the configured factory and connects it to {@code new InetSocketAddress(host, port)},
 * then layers TLS on top when SSL is enabled, so validating inside {@link Socket#connect} covers
 * both plain/STARTTLS and SSL connections, for connection tests and for sending alike. TLS still
 * sees the original host name, so server identity checks are unaffected.
 */
public class GuardedSocketFactory extends SocketFactory {

  private final OutboundAddressGuard guard;

  public GuardedSocketFactory(OutboundAddressGuard guard) {
    this.guard = guard;
  }

  @Override
  public Socket createSocket() {
    return new GuardedSocket(guard);
  }

  @Override
  public Socket createSocket(String host, int port) throws IOException {
    Socket socket = createSocket();
    socket.connect(InetSocketAddress.createUnresolved(host, port));
    return socket;
  }

  @Override
  public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
      throws IOException {
    Socket socket = createSocket();
    socket.bind(new InetSocketAddress(localHost, localPort));
    socket.connect(InetSocketAddress.createUnresolved(host, port));
    return socket;
  }

  @Override
  public Socket createSocket(InetAddress address, int port) throws IOException {
    return createSocket(address.getHostAddress(), port);
  }

  @Override
  public Socket createSocket(InetAddress address, int port, InetAddress localAddress,
      int localPort) throws IOException {
    return createSocket(address.getHostAddress(), port, localAddress, localPort);
  }

  /**
   * A socket that ignores whatever address the caller resolved and connects only to an address
   * the guard has just validated for the requested host name.
   */
  static final class GuardedSocket extends Socket {

    private final OutboundAddressGuard guard;

    GuardedSocket(OutboundAddressGuard guard) {
      this.guard = guard;
    }

    @Override
    public void connect(SocketAddress endpoint, int timeout) throws IOException {
      if (!(endpoint instanceof InetSocketAddress target)) {
        throw new IOException("Unsupported address type");
      }
      InetAddress[] allowed = guard.resolveAllowed(target.getHostString());
      super.connect(new InetSocketAddress(allowed[0], target.getPort()), timeout);
    }
  }
}
