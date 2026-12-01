import java.security.SecureRandom;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Utility class for securely hashing and verifying user passwords.
 *
 * Uses PBKDF2WithHmacSHA256 with a unique, randomly generated salt
 * for each password.
 *
 * Stored password format:
 * pbkdf2-sha256:iterations:base64Salt:base64Hash
 *
 * Passwords are never stored directly. The stored representation
 * contains the algorithm identifier, iteration count, salt, and
 * derived hash needed for future verification.
 *
 * This class does not interact directly with the database.
 */
public final class PasswordHasher {

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String FORMAT_ID = "pbkdf2-sha256";
    private static final int ITERATIONS = 600_000;
    private static final int SALT_LENGTH = 16;
    private static final int HASH_LENGTH = 256;
    private static final int MAX_ITERATIONS = 2_000_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Private constructor prevents instances of this utility class.
     */
    private PasswordHasher() {}

    /**
     * Generates a salted PBKDF2 hash of a password.
     *
     * A new random salt is generated on every call. Consequently,
     * hashing the same password twice normally produces different
     * stored values.
     *
     * @param password plaintext password to hash
     * @return encoded string containing the algorithm identifier,
     *         iteration count, salt, and derived password hash
     * @throws IllegalArgumentException if password is null or empty
     * @throws IllegalStateException if the cryptographic operation fails
     */
    public static String hash(String password) {

        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Password cannot be empty.");
        }

        // Generate a unique salt for this password.
        byte[] salt = new byte[SALT_LENGTH];
        RANDOM.nextBytes(salt);

        // Derive the password hash using PBKDF2.
        byte[] derivedHash = deriveHash(password, salt, ITERATIONS);

        // Encode the salt and hash so they can be stored as text.
        String encodedSalt = Base64.getEncoder().encodeToString(salt);
        String encodedHash = Base64.getEncoder().encodeToString(derivedHash);

        // Include everything required for future verification.
        return FORMAT_ID + ":" + ITERATIONS + ":" + encodedSalt + ":" + encodedHash;
    }

    /**
     * Verifies a supplied password against a previously stored hash.
     *
     * Extracts the stored salt and iteration count, derives a new
     * hash using the supplied password, and compares the results.
     *
     * @param password plaintext password supplied during login
     * @param storedHash encoded hash previously created by hash()
     * @return true if the password matches; false otherwise
     * @throws IllegalStateException if the cryptographic operation fails
     */
    public static boolean verify(String password, String storedHash) {
        if (password == null || storedHash == null) {
            return false;
        }

        try {
            String[] parts = storedHash.split(":", -1);

            // Validate the number of fields and algorithm identifier.
            if (parts.length != 4 || !FORMAT_ID.equals(parts[0])) {
                return false;
            }

            // Read and validate the stored iteration count.
            int iterations = Integer.parseInt(parts[1]);

            if (iterations < ITERATIONS || iterations > MAX_ITERATIONS) {
                return false;
            }

            // Decode the stored salt and expected hash.
            byte[] salt = Base64.getDecoder().decode(parts[2]);

            byte[] expectedHash = Base64.getDecoder().decode(parts[3]);

            // Reject incorrectly sized or malformed stored values.
            if (salt.length != SALT_LENGTH || expectedHash.length != HASH_LENGTH / 8) {
                return false;
            }

            // Derive a hash from the password entered at login.
            byte[] actualHash = deriveHash(password, salt, iterations);

            // Compare byte arrays without an early-exit comparison.
            return MessageDigest.isEqual(expectedHash, actualHash);

        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Derives password hash bytes using PBKDF2-HMAC-SHA256.
     *
     * This private helper is shared by hash() and verify() so
     * both operations use the same cryptographic implementation.
     *
     * @param password password to derive a hash from
     * @param salt salt used during key derivation
     * @param iterations number of PBKDF2 iterations
     * @return derived password hash as a byte array
     * @throws IllegalStateException if PBKDF2 is unavailable or fails
     */
    private static byte[] deriveHash(String password, byte[] salt, int iterations) {

        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations,HASH_LENGTH);

        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM);

            return factory.generateSecret(spec).getEncoded();

        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing failed.", e);

        } finally {
            // Clear the password copy held by PBEKeySpec.
            spec.clearPassword();
        }
    }
}
