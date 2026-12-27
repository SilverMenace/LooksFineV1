# Semgrep for the benchmark. The rule packs are downloaded once, here, so every scan runs offline and every
# case is checked with exactly the same rules (their fingerprint is printed with each scan).
FROM semgrep/semgrep:1.189.0
RUN mkdir -p /rules && for pack in java security-audit owasp-top-ten; do \
        wget -q -O "/rules/$pack.yml" "https://semgrep.dev/c/p/$pack" || exit 1; \
    done
COPY docker/scan-semgrep.sh /usr/local/bin/scan
RUN chmod 755 /usr/local/bin/scan
ENTRYPOINT []
CMD ["/usr/local/bin/scan"]
