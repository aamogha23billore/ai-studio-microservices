package com.ai.SpringAiDemo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import java.net.URI;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

@Service
public class ImageService {
    private final RestClient client;
    private final URI endpoint;
    private final Semaphore generation = new Semaphore(1);
    public record ImageData(String b64_json) {}
    public record ImageResponse(List<ImageData> data) {}

    public ImageService(@Value("${ai.image.local-url}") String url) {
        endpoint = URI.create(url);
        if (!"http".equals(endpoint.getScheme()) || !"127.0.0.1".equals(endpoint.getHost())
                || endpoint.getUserInfo()!=null || endpoint.getPort()!=7860)
            throw new IllegalArgumentException("Image provider must be the local server on port 7860");
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(600000);
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public byte[] generateImage(String prompt) {
        if (prompt == null || prompt.isBlank() || prompt.length() > 4000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prompt must contain 1 to 4000 characters");
        if (!generation.tryAcquire())
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Image generation already running");
        try {
            var result = client.post().uri(endpoint).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(Map.of("prompt",prompt.strip(),"size","512x512","n",1,"response_format","b64_json"))
                .retrieve().body(ImageResponse.class);
            if(result==null || result.data()==null || result.data().isEmpty() || result.data().getFirst().b64_json()==null)
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Empty image provider response");
            byte[] png=Base64.getDecoder().decode(result.data().getFirst().b64_json());
            if(png.length<8 || png.length>2097152 || png[0]!=(byte)137 || png[1]!=80 || png[2]!=78 || png[3]!=71 || png[4]!=13 || png[5]!=10 || png[6]!=26 || png[7]!=10)
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Invalid PNG response");
            return png;
        } catch(RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Local image server unavailable or timed out");
        } catch(IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Invalid image encoding");
        } finally { generation.release(); }
    }
}
