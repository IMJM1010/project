<?php
declare(strict_types=1);

final class DbFailure extends RuntimeException {}
final class RuleFailure extends RuntimeException {
    public function __construct(public string $rule, string $message, public int $http = 400) {
        parent::__construct($message);
    }
}
final class OracleDb {
    private $conn;
    public function __construct(string $user, string $password) {
        if (!extension_loaded('oci8')) throw new DbFailure('OCI8 is not installed');
        if ($user === '' || $password === '') throw new DbFailure('Missing database configuration');
        $this->conn = @oci_connect($user, $password, '//203.249.87.57:1521/orcl', 'AL32UTF8');
        if (!$this->conn) $this->fail(null);
        $this->execute("ALTER SESSION SET TIME_ZONE = 'Asia/Seoul'");
        $this->commit();
    }
    public static function fromEnvironment(): self {
        $user = (string)getenv('BOWLING_DB_USER');
        $password = (string)getenv('BOWLING_DB_PASSWORD');

        if ($user === '' || $password === '') {
            $config = require dirname(__DIR__) . '/config.php';
            $user = $config['username'];
            $password = $config['password'];
        }

        return new self($user, $password);
    }
    private function fail($handle): never {
        $e = $handle === null ? oci_error() : oci_error($handle);
        $code = (int)($e['code'] ?? 0);
        // Do not expose Oracle messages, connection strings or SQL to HTTP clients.
        throw new DbFailure('Oracle operation failed (code ' . $code . ')', $code);
    }
    private function statement(string $sql, array &$bind) {
        $s = @oci_parse($this->conn, $sql);
        if (!$s) $this->fail($this->conn);
        foreach ($bind as $key => &$value) {
            $type = is_int($value) ? OCI_B_INT : SQLT_CHR;
            if (!@oci_bind_by_name($s, ':' . $key, $value, -1, $type)) {
                $this->fail($s);
            }
        }
        unset($value);
        return $s;
    }
    public function rows(string $sql, array $bind = []): array {
        $s = $this->statement($sql, $bind);
        try {
            if (!@oci_execute($s, OCI_NO_AUTO_COMMIT)) $this->fail($s);
            $rows = [];
            while (($r = oci_fetch_array($s, OCI_ASSOC | OCI_RETURN_NULLS)) !== false) $rows[] = $r;
            return $rows;
        } finally { oci_free_statement($s); }
    }
    public function one(string $sql, array $bind = []): ?array {
        return $this->rows($sql, $bind)[0] ?? null;
    }
    public function execute(string $sql, array $bind = []): int {
        $s = $this->statement($sql, $bind);
        try {
            if (!@oci_execute($s, OCI_NO_AUTO_COMMIT)) $this->fail($s);
            return oci_num_rows($s);
        } finally { oci_free_statement($s); }
    }
    public function insertId(string $sql, array $bind): int {
        $s = $this->statement($sql, $bind);
        $id = '';
        try {
            if (!@oci_bind_by_name($s, ':new_id', $id, 40, SQLT_CHR)) $this->fail($s);
            if (!@oci_execute($s, OCI_NO_AUTO_COMMIT)) $this->fail($s);
            if (oci_num_rows($s) !== 1 || (int)$id <= 0) throw new DbFailure('Insert did not return an ID');
            return (int)$id;
        } finally { oci_free_statement($s); }
    }
    public function commit(): void {
        if (!@oci_commit($this->conn)) $this->fail($this->conn);
    }
    public function transaction(callable $work): mixed {
        try {
            $result = $work();
            $this->commit();
            return $result;
        } catch (Throwable $e) {
            @oci_rollback($this->conn);
            throw $e;
        }
    }
}
