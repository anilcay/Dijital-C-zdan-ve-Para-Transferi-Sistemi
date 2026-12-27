package com.anilcay.wallet.auth;

import com.anilcay.wallet.common.ApiException;
import com.anilcay.wallet.common.ErrorCode;
import com.anilcay.wallet.wallet.Wallet;
import com.anilcay.wallet.wallet.WalletService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    // BCrypt ignores everything after the 72nd byte.
    static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository userRepository;
    private final WalletService walletService;
    private final TokenService tokenService;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AuthService(UserRepository userRepository, WalletService walletService, TokenService tokenService,
            PasswordEncoder passwordEncoder, Clock clock) {
        this.userRepository = userRepository;
        this.walletService = walletService;
        this.tokenService = tokenService;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /** One transaction: there is never a user without a wallet. */
    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.email())) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_EXISTS);
        }
        // PostgreSQL stores microseconds, Java's clock can be more precise.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        User user = new User(request.email(), passwordEncoder.encode(request.password()), now);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Another request registered the same email after the check above. uq_users_email decides the winner.
            throw new ApiException(ErrorCode.EMAIL_ALREADY_EXISTS);
        }
        Wallet wallet = walletService.createWallet(user.getId(), now);
        return new RegisterResponse(user.getEmail(), wallet.getWalletNumber());
    }

    // Not transactional: BCrypt is slow on purpose and should not hold a database connection meanwhile.
    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.email())
                .filter(found -> passwordMatches(request.password(), found.getPasswordHash()))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));
        return new LoginResponse(tokenService.createToken(user.getId()), "Bearer", tokenService.getTtlSeconds(),
                walletService.getWalletNumber(user.getId()));
    }

    private boolean passwordMatches(String password, String hash) {
        // Without the length check, the right 72 bytes followed by anything would be accepted.
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES
                && passwordEncoder.matches(password, hash);
    }
}
