public class PasswordHasherTest {
    
    public static void main(String[] args) {

        String password = "TestPassword123!";

        String hash1 = PasswordHasher.hash(password);
        String hash2 = PasswordHasher.hash(password);

        check(
            "Correct password accepted",
            PasswordHasher.verify(password, hash1)
        );

        check(
            "Incorrect password rejected",
            !PasswordHasher.verify("WrongPassword", hash1)
        );

        check(
            "Same password produces different hashes",
            !hash1.equals(hash2)
        );

        check(
            "Second hash verifies correctly",
            PasswordHasher.verify(password, hash2)
        );

        check(
            "Malformed hash rejected",
            !PasswordHasher.verify(password, "invalid")
        );

        check(
            "Null password rejected",
            !PasswordHasher.verify(null, hash1)
        );

        check(
            "Null stored hash rejected",
            !PasswordHasher.verify(password, null)
        );

        check(
            "Modified password rejected",
            !PasswordHasher.verify(password + "x", hash1)
        );
    }

    private static void check(String name, boolean passed) {
        if (!passed) {
            throw new AssertionError("FAILED: " + name);
        }

        System.out.println("PASS: " + name);
    }
}
