package com.mailpilot.hello.greeting.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.hello.greeting.application.GreetingService;
import com.mailpilot.hello.greeting.application.GreetingService.GreetingView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/hello/greetings")
public class GreetingController {

    private final GreetingService greetings;

    public GreetingController(GreetingService greetings) {
        this.greetings = greetings;
    }

    @PostMapping
    @RequiresPermission("hello.greeting.create")
    public ResponseEntity<ApiResponse<GreetingView>> create(@Valid @RequestBody CreateGreetingRequest request) {
        GreetingView created = greetings.create(request.message());
        return ResponseEntity.created(URI.create("/api/v1/hello/greetings/" + created.id()))
                .body(ApiResponse.of(created));
    }

    @GetMapping
    @RequiresPermission("hello.greeting.view")
    public ApiResponse<List<GreetingView>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(200) int size) {
        return ApiResponse.page(greetings.list(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))));
    }

    @GetMapping("/{id}")
    @RequiresPermission("hello.greeting.view")
    public ApiResponse<GreetingView> get(@PathVariable UUID id) {
        return ApiResponse.of(greetings.get(id));
    }

    public record CreateGreetingRequest(
            @NotBlank(message = "Enter a message.") @Size(max = 200, message = "Use at most 200 characters.")
                    String message) {}
}
