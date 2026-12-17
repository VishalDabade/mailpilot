package com.mailpilot.identity.authserver.infrastructure;

import com.mailpilot.identity.account.application.BootstrapService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** The permission catalog and the default roles at every start; the first Super Admin when {@code mailpilot.identity.bootstrap.enabled=true}. */
@Component
public class BootstrapRunner implements ApplicationRunner {

    private final BootstrapService bootstrap;
    private final IdentityProperties props;

    public BootstrapRunner(BootstrapService bootstrap, IdentityProperties props) {
        this.bootstrap = bootstrap;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrap.ensurePermissions();
        bootstrap.ensureRoles();
        IdentityProperties.Bootstrap config = props.bootstrap();
        if (config.enabled() && config.admin() != null) {
            IdentityProperties.Admin admin = config.admin();
            bootstrap.ensureFirstAdmin(admin.email(), admin.name(), admin.password());
        }
    }
}
