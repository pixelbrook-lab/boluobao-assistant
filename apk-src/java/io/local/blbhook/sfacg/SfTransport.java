package io.local.blbhook.sfacg;

public interface SfTransport {
    SfClient.Response get(String pathAndQuery);

    SfClient.Response put(String path, String jsonBody);
}
