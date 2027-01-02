-- 認証試行のたびに数える、接続元ごとの直近の記録（認証失敗・認証とセッション・専ブラトークン）
CREATE INDEX idx_session_logs_ip ON session_logs(ip, created_at);
CREATE INDEX idx_client_token_logs_ip ON client_token_logs(ip, created_at);
CREATE INDEX idx_auth_failed_logs_ip ON auth_failed_logs(ip, created_at);
