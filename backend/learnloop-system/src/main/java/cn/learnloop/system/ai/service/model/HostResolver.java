package cn.learnloop.system.ai.service.model;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

/**
 * 出站主机名解析抽象，生产默认使用 {@link InetAddress#getAllByName(String)}，测试可注入替身。
 */
@FunctionalInterface
public interface HostResolver {

    List<InetAddress> resolveAll(String hostname) throws UnknownHostException;
}
