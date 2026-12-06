/* Test server, loopback only, with fake credentials and an ephemeral CA. */
#include <assert.h>
#include <arpa/inet.h>
#include <openssl/ssl.h>
#include <signal.h>
#include <stdio.h>
#include <unistd.h>

int main(int argc, char **argv) {
    assert(argc == 4);
    signal(SIGPIPE, SIG_IGN);
    alarm(30);
    SSL_CTX *ctx = SSL_CTX_new(TLS_server_method());
    assert(ctx != NULL);
    assert(SSL_CTX_set_min_proto_version(ctx, TLS1_3_VERSION));
    assert(SSL_CTX_set_max_proto_version(ctx, TLS1_3_VERSION));
    assert(SSL_CTX_set1_groups_list(ctx, argv[3]));
    assert(SSL_CTX_use_certificate_file(ctx, argv[1], SSL_FILETYPE_PEM));
    assert(SSL_CTX_use_PrivateKey_file(ctx, argv[2], SSL_FILETYPE_PEM));
    SSL_CTX_set_session_cache_mode(ctx, SSL_SESS_CACHE_OFF);
    SSL_CTX_set_options(ctx, SSL_OP_NO_TICKET);
    int listener = socket(AF_INET, SOCK_STREAM, 0);
    assert(listener >= 0);
    struct sockaddr_in address = {.sin_family = AF_INET, .sin_port = 0};
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    socklen_t address_size = sizeof(address);
    assert(bind(listener, (struct sockaddr *)&address, address_size) == 0);
    assert(listen(listener, 1) == 0);
    assert(getsockname(listener, (struct sockaddr *)&address, &address_size) == 0);
    printf("%u\n", ntohs(address.sin_port));
    fflush(stdout);
    int connection = accept(listener, NULL, NULL);
    assert(connection >= 0);
    SSL *ssl = SSL_new(ctx);
    assert(ssl && SSL_set_fd(ssl, connection));
    const int accepted = SSL_accept(ssl);
    const char *group = accepted == 1 ? SSL_get0_group_name(ssl) : NULL;
    char data[256] = {0};
    const int bytes = accepted == 1 ? SSL_read(ssl, data, sizeof(data)) : 0;
    printf("group=%s resumed=%d application_bytes=%d\n", group ? group : "none",
           accepted == 1 ? SSL_session_reused(ssl) : 0, bytes > 0 ? bytes : 0);
    SSL_free(ssl);
    close(connection);
    close(listener);
    SSL_CTX_free(ctx);
    return 0;
}
