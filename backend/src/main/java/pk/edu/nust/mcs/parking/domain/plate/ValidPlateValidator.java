package pk.edu.nust.mcs.parking.domain.plate;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java reflection validator for {@link ValidPlate}-annotated fields and record components.
 */
// SC:ANNOTATION - inspects runtime @ValidPlate metadata via Java reflection
public final class ValidPlateValidator {

    private ValidPlateValidator() {
    }

    /**
     * requires: target is non-null
     * effects:  inspects all {@link ValidPlate}-annotated record components or fields on {@code target}
     *           and returns an unmodifiable list of human-readable violation messages (empty if valid)
     */
    // SC:SPEC - explicit reflection validation contract
    public static List<String> validate(Object target) {
        // SC:PRECOND - reject null object
        if (target == null) {
            throw new IllegalArgumentException("target must not be null");
        }
        List<String> violations = new ArrayList<>();
        Class<?> type = target.getClass();

        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                ValidPlate annotation = component.getAnnotation(ValidPlate.class);
                if (annotation != null) {
                    Object value = readRecordComponent(target, component);
                    validateValue(component.getName(), value, annotation, violations);
                }
            }
        } else {
            for (Field field : type.getDeclaredFields()) {
                ValidPlate annotation = field.getAnnotation(ValidPlate.class);
                if (annotation != null) {
                    Object value = readField(target, field);
                    validateValue(field.getName(), value, annotation, violations);
                }
            }
        }
        return List.copyOf(violations);
    }

    /**
     * requires: target is non-null
     * effects:  validates {@code target} and throws {@link IllegalArgumentException} if any
     *           {@link ValidPlate} constraint fails
     */
    public static void validateOrThrow(Object target) {
        List<String> violations = validate(target);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", violations));
        }
    }

    private static Object readRecordComponent(Object target, RecordComponent component) {
        try {
            return component.getAccessor().invoke(target);
        } catch (IllegalAccessException | InvocationTargetException ex) {
            throw new IllegalStateException("Cannot inspect record component " + component.getName(), ex);
        }
    }

    private static Object readField(Object target, Field field) {
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException("Cannot inspect field " + field.getName(), ex);
        }
    }

    private static void validateValue(String name, Object value, ValidPlate annotation, List<String> violations) {
        PlateNumber plate;
        // SC:CAST-DOWN - pattern instanceof distinguishes String and PlateNumber values safely
        if (value instanceof PlateNumber pn) {
            plate = pn;
        } else if (value instanceof String s) {
            try {
                plate = PlateNumber.of(s);
            } catch (IllegalArgumentException ex) {
                violations.add(name + ": " + annotation.message());
                return;
            }
        } else {
            violations.add(name + ": " + annotation.message());
            return;
        }

        if (!annotation.format().accepts(plate)) {
            violations.add(name + ": " + annotation.message() + " (expected format " + annotation.format() + ")");
        }
    }
}
