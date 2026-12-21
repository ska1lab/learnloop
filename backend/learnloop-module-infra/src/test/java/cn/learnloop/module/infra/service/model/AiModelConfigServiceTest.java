package cn.learnloop.module.infra.service.model;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.infra.dal.dataobject.InfraAiModelConfigDO;
import cn.learnloop.module.infra.dal.mapper.InfraAiModelConfigMapper;
import cn.learnloop.module.infra.enums.InfraErrorCodeConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AiModelConfigServiceTest {

    @Mock
    private InfraAiModelConfigMapper mapper;

    @Test
    void masksAndEncryptsApiKeyWhenCryptoKeyPresent() {
        ApiKeyProtector protector = new ApiKeyProtector("unit-test-crypto-key");
        AiModelConfigService service = new AiModelConfigService(mapper, protector);

        service.create("default-chat", "chat", "openai-compatible",
                "https://api.example.com/v1", "gpt-test", "sk-1234567890abcd", "", true, true, "");

        ArgumentCaptor<InfraAiModelConfigDO> captor = ArgumentCaptor.forClass(InfraAiModelConfigDO.class);
        verify(mapper).insert(captor.capture());
        InfraAiModelConfigDO saved = captor.getValue();
        assertEquals("sk-****abcd", saved.getApiKeyMasked());
        assertNotEquals("sk-1234567890abcd", saved.getApiKeyEncrypted());
        assertFalse(saved.toString().contains("sk-1234567890abcd"));
        assertFalse(saved.toString().contains(saved.getApiKeyEncrypted()));
    }

    @Test
    void rejectsPlaintextApiKeyWhenCryptoKeyMissing() {
        ApiKeyProtector protector = new ApiKeyProtector("");
        AiModelConfigService service = new AiModelConfigService(mapper, protector);

        ServiceException ex = assertThrows(ServiceException.class, () ->
                service.create("embed", "embedding", "openai", "https://api.example.com/v1",
                        "text-embed", "sk-plaintext", "", true, false, ""));
        assertEquals(InfraErrorCodeConstants.AI_MODEL_CRYPTO_KEY_MISSING.code(), ex.getCode());
    }
}
