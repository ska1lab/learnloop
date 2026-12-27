package cn.learnloop.system.ai.material.validation;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;

/**
 * 安全 StAX 工厂：禁用 DTD、外部实体与外部 schema，防止 XXE/实体扩展攻击。
 * <p>核心 StAX 属性（禁用 DTD、禁止外部实体）必须生效，否则失败关闭；
 * JAXP 外部资源属性属于可选加固项，实现不支持时忽略（此时 DTD 与外部实体仍已被核心属性禁用）。</p>
 */
final class SecureXml {

    private SecureXml() {
    }

    static XMLInputFactory newFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        setRequired(factory, XMLInputFactory.SUPPORT_DTD, false);
        setRequired(factory, XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        setRequired(factory, XMLInputFactory.IS_COALESCING, false);
        setOptional(factory, XMLConstants.ACCESS_EXTERNAL_DTD, "");
        setOptional(factory, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory;
    }

    private static void setRequired(XMLInputFactory factory, String property, Object value) {
        try {
            factory.setProperty(property, value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("StAX security property unsupported: " + property, ex);
        }
    }

    private static void setOptional(XMLInputFactory factory, String property, Object value) {
        try {
            factory.setProperty(property, value);
        } catch (IllegalArgumentException ignored) {
            // 实现不支持该 JAXP 属性；安全基线由 SUPPORT_DTD=false 与外部实体禁用属性保证。
        }
    }
}
