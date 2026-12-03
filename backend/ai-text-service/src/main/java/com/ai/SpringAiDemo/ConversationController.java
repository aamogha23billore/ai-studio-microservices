package com.ai.SpringAiDemo;

import java.util.*;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {
    private final JdbcTemplate db;
    private final ChatModel model;
    private final TransactionTemplate tx;

    public ConversationController(JdbcTemplate db, ChatModel model, TransactionTemplate tx) {
        this.db = db;
        this.model = model;
        this.tx = tx;
    }

    public record Title(String title) {}
    public record Input(String content) {}
    private String owner(Jwt jwt) { return jwt.getSubject(); }
    private String checked(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid text length");
        return value.strip();
    }
    private void requireOwner(UUID id, String owner) {
        if (db.queryForList("SELECT id FROM conversations WHERE id=? AND owner_id=?", id, owner).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @GetMapping
    public List<Map<String,Object>> list(@AuthenticationPrincipal Jwt jwt) {
        return db.queryForList("SELECT id,title,created_at,updated_at FROM conversations WHERE owner_id=? ORDER BY updated_at DESC LIMIT 200", owner(jwt));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(@AuthenticationPrincipal Jwt jwt, @RequestBody Title body) {
        String title = checked(body.title(),120);
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO conversations(id,owner_id,title) VALUES(?,?,?)",id,owner(jwt),title);
        return Map.of("id",id,"title",title);
    }
    @GetMapping("/{id}/messages")
    public List<Map<String,Object>> messages(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
        requireOwner(id,owner(jwt));
        return db.queryForList("SELECT m.id,m.role,m.content,m.created_at FROM messages m JOIN conversations c ON c.id=m.conversation_id WHERE c.id=? AND c.owner_id=? ORDER BY m.id",id,owner(jwt));
    }
    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rename(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody Title body) {
        if(db.update("UPDATE conversations SET title=?,updated_at=now() WHERE id=? AND owner_id=?",checked(body.title(),120),id,owner(jwt))==0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
        if(db.update("DELETE FROM conversations WHERE id=? AND owner_id=?",id,owner(jwt))==0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    @PostMapping("/{id}/messages")
    public Map<String,String> send(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody Input body) {
        String user=owner(jwt);
        String content=checked(body.content(),4000);
        requireOwner(id,user);
        String answer=model.call(buildPrompt(id,user,content)).getResult().getOutput().getText();
        saveExchange(id,user,content,answer);
        return Map.of("content",answer);
    }

    private Prompt buildPrompt(UUID id, String user, String content) {
        List<Map<String,Object>> recent=db.queryForList("SELECT role,content FROM (SELECT m.id,m.role,m.content FROM messages m JOIN conversations c ON c.id=m.conversation_id WHERE c.id=? AND c.owner_id=? ORDER BY m.id DESC LIMIT 8) recent ORDER BY id",id,user);
        List<Message> context=new ArrayList<>();
        context.add(new SystemMessage("You are a helpful AI assistant. Be accurate and concise."));
        for(var row:recent) {
            String text=(String)row.get("content");
            if(text.length()>1500) text=text.substring(0,1500);
            context.add("user".equals(row.get("role"))?new UserMessage(text):new AssistantMessage(text));
        }
        context.add(new UserMessage(content));
        return new Prompt(context);
    }

    private void saveExchange(UUID id, String user, String content, String answer) {
        if(answer==null || answer.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Empty model response");
        tx.executeWithoutResult(status -> {
            if(db.update("UPDATE conversations SET updated_at=now() WHERE id=? AND owner_id=?",id,user)==0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            db.update("INSERT INTO messages(conversation_id,role,content) VALUES (?,'user',?),(?,'assistant',?)",id,content,id,answer);
        });
    }

    // Base64 keeps arbitrary UTF-8 text (including newlines) inside one SSE data field.
    private static void event(OutputStream out,String type,String value) {
        String encoded=Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
        try {
            out.write(("event: "+type+"\ndata: "+encoded+"\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch(IOException e) { throw new UncheckedIOException(e); }
    }

    @PostMapping(value="/{id}/messages/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> stream(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody Input body) {
        String user=owner(jwt);
        String content=checked(body.content(),4000);
        requireOwner(id,user);
        Prompt prompt=buildPrompt(id,user,content);
        StreamingResponseBody response=out -> {
            StringBuilder answer=new StringBuilder();
            try {
                event(out,"ready","");
                model.stream(prompt).timeout(Duration.ofSeconds(90)).doOnNext(chunk -> {
                    if(chunk.getResult()==null || chunk.getResult().getOutput()==null) return;
                    String text=chunk.getResult().getOutput().getText();
                    if(text==null || text.isEmpty()) return;
                    if(answer.length()+text.length()>100000) throw new IllegalStateException("Response too long");
                    event(out,"token",text);
                    answer.append(text);
                }).blockLast();
                saveExchange(id,user,content,answer.toString());
                event(out,"done","");
            } catch(UncheckedIOException disconnected) {
                // A failed write cancels the reactive stream; do not save an incomplete exchange.
            } catch(Exception failure) {
                try { event(out,"error","Generation failed. Reload history before retrying."); }
                catch(UncheckedIOException disconnected) { /* Client already left. */ }
            }
        };
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM)
            .header("Cache-Control","no-cache, no-transform")
            .header("X-Accel-Buffering","no").body(response);
    }
}

