/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.support;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.NoSuchBeanException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bean references in the constructor and factory method arguments of a <code>#class:</code> value, and factory beans
 * from the registry.
 */
public class PropertyBindingSupportBeanReferenceTest extends ContextTestSupport {

    private static final String ZOO = "#class:" + Zoo.class.getName();
    private static final String ANIMAL = "#class:" + Animal.class.getName();

    @Test
    public void testConstructorPlainReference() throws Exception {
        Animal tiger = new Animal("Tiger", true);
        context.getRegistry().bind("myAnimal", tiger);

        Zoo zoo = (Zoo) PropertyBindingSupport.resolveBean(context, ZOO + "('#myAnimal')");
        assertSame(tiger, zoo.getAnimal());

        // the same with #bean:
        zoo = (Zoo) PropertyBindingSupport.resolveBean(context, ZOO + "('#bean:myAnimal')");
        assertSame(tiger, zoo.getAnimal());
    }

    @Test
    public void testConstructorPlainReferenceNotFound() {
        // fails instead of passing null to the constructor
        Exception e = assertThrows(Exception.class,
                () -> PropertyBindingSupport.resolveBean(context, ZOO + "('#myAnimal')"));
        NoSuchBeanException nsb = findCause(e, NoSuchBeanException.class);
        assertEquals("myAnimal", nsb.getName());
    }

    @Test
    public void testConstructorStringArgumentKeepsText() throws Exception {
        // no bean of that name: a String argument starting with # is text
        Animal animal = (Animal) PropertyBindingSupport.resolveBean(context, ANIMAL + "('#ff0000', false)");
        assertEquals("#ff0000", animal.getName());
        assertFalse(animal.isDangerous());

        // with a bean of that name, it is a reference
        context.getRegistry().bind("myName", "Acme");
        animal = (Animal) PropertyBindingSupport.resolveBean(context, ANIMAL + "('#myName', false)");
        assertEquals("Acme", animal.getName());
    }

    @Test
    public void testFactoryMethodPlainReference() throws Exception {
        Animal tiger = new Animal("Tiger", true);
        context.getRegistry().bind("myAnimal", tiger);

        Zoo zoo = (Zoo) PropertyBindingSupport.resolveBean(context, ZOO + "#of('#myAnimal')");
        assertSame(tiger, zoo.getAnimal());
    }

    @Test
    public void testFactoryBeanInstanceMethod() throws Exception {
        context.getRegistry().bind("myFactory", new ZooKeeper("x-"));

        Animal animal = (Animal) PropertyBindingSupport.resolveBean(context, ANIMAL + "#myFactory:createAnimal('Tiger')");
        assertEquals("x-Tiger", animal.getName());
        assertTrue(animal.isDangerous());

        animal = (Animal) PropertyBindingSupport.resolveBean(context, ANIMAL + "#myFactory:createDefault");
        assertEquals("x-Default", animal.getName());
        assertFalse(animal.isDangerous());
    }

    @Test
    public void testFactoryBeanStaticMethodOfClass() throws Exception {
        // a factory class (not in the registry) with static factory methods, as before
        Animal animal = (Animal) PropertyBindingSupport.resolveBean(context,
                ANIMAL + "#" + AnimalFactory.class.getName() + ":createAnimal('Tiger')");
        assertEquals("Tiger", animal.getName());
        assertTrue(animal.isDangerous());
    }

    private static <T extends Throwable> T findCause(Throwable e, Class<T> type) {
        Throwable t = e;
        while (t != null) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
            t = t.getCause();
        }
        throw new AssertionError("No " + type.getSimpleName() + " in " + e, e);
    }

    public static class Zoo {
        private final Animal animal;

        public Zoo(Animal animal) {
            this.animal = animal;
        }

        public static Zoo of(Animal animal) {
            return new Zoo(animal);
        }

        public Animal getAnimal() {
            return animal;
        }
    }

    /**
     * A factory with instance methods, used as a factory bean from the registry.
     */
    public static class ZooKeeper {
        private final String prefix;

        public ZooKeeper(String prefix) {
            this.prefix = prefix;
        }

        public Animal createAnimal(String name) {
            return new Animal(prefix + name, true);
        }

        public Animal createDefault() {
            return new Animal(prefix + "Default", false);
        }
    }
}
