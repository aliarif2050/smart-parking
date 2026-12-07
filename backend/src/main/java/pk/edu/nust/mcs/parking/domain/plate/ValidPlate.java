package pk.edu.nust.mcs.parking.domain.plate;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field or record component whose {@link String} or {@link PlateNumber} value
 * must normalize cleanly and conform to the specified {@link PlateFormat}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
// SC:ANNOTATION - custom runtime annotation inspected via reflection in ValidPlateValidator
public @interface ValidPlate {

    /** Expected regional format for the annotated plate value. */
    PlateFormat format() default PlateFormat.ANY;

    /** Validation error message emitted when the plate fails format validation. */
    String message() default "Invalid plate number";
}
