package com.mailpilot.delivery.account.api;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.web.ApiResponse;
import com.mailpilot.delivery.account.application.SendingAccountService;
import com.mailpilot.delivery.account.application.SendingAccountService.AccountInput;
import com.mailpilot.delivery.account.application.SendingAccountService.AccountView;
import com.mailpilot.delivery.account.application.SendingAccountService.Check;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** One-step set-up of a sending address: provider, sender and mailbox for replies and bounces. */
@RestController
@RequestMapping("/api/v1/delivery/sending-accounts")
@Tag(name = "Sending accounts", description = "Set up an address: sending, sender and its mailbox, in one step")
public class SendingAccountController {

    private final SendingAccountService accounts;

    public SendingAccountController(SendingAccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/test")
    @RequiresPermission(SendingAccountService.PROVIDER_CREATE)
    @Operation(summary = "Sign in for sending and to the mailbox, and look at the domain; nothing is saved")
    public ApiResponse<List<Check>> test(@RequestBody AccountInput in) {
        return ApiResponse.of(accounts.test(in));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(SendingAccountService.PROVIDER_CREATE)
    @Operation(summary = "Create the provider, the sender and the mailbox together (all or nothing)")
    public ApiResponse<AccountView> create(@RequestBody AccountInput in) {
        return ApiResponse.of(accounts.create(in));
    }
}
