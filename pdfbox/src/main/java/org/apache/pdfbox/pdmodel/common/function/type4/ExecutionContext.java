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
package org.apache.pdfbox.pdmodel.common.function.type4;

import java.util.Stack;

/**
 * Makes up the execution context, holding the available operators and the execution stack.
 *
 */
public class ExecutionContext
{

    // The PDF specification limits the operand stack to 100 entries, be more lenient
    private static final int MAX_STACK_SIZE = 1000;

    // Procedures are nested as deep as their braces, unless they are executed from the stack
    private static final int MAX_DEPTH = 100;

    // Without procedures executed from the stack, each instruction is executed at most once
    private static final int MAX_EXECUTIONS_PER_INSTRUCTION = 10;

    private final Operators operators;
    private final Stack<Object> stack = new Stack<Object>();

    private int depth;
    private long maxInstructions;
    private long executedInstructions;

    /**
     * Creates a new execution context.
     * @param operatorSet the operator set
     */
    public ExecutionContext(Operators operatorSet)
    {
        this.operators = operatorSet;
    }

    /**
     * Called before the given instruction sequence is executed. The executed instructions of the
     * outermost sequence and of all sequences it executes are limited in proportion to the size
     * of the outermost sequence.
     *
     * @param sequence the instruction sequence to be executed
     * @throws IllegalStateException if the sequences are nested too deep
     */
    void enterSequence(InstructionSequence sequence)
    {
        if (depth == 0)
        {
            maxInstructions = (long) MAX_EXECUTIONS_PER_INSTRUCTION *
                    sequence.getInstructionCount();
            executedInstructions = 0;
        }
        if (++depth > MAX_DEPTH)
        {
            throw new IllegalStateException("procedures are nested deeper than " + MAX_DEPTH +
                    " levels");
        }
    }

    /**
     * Called after an instruction sequence has been executed.
     */
    void leaveSequence()
    {
        depth--;
    }

    /**
     * Called after each executed instruction.
     *
     * @throws IllegalStateException if too many instructions have been executed or the stack has
     * become too large
     */
    void instructionExecuted()
    {
        if (++executedInstructions > maxInstructions)
        {
            throw new IllegalStateException("more than " + maxInstructions +
                    " instructions executed");
        }
        if (stack.size() > MAX_STACK_SIZE)
        {
            throw new IllegalStateException("stack has more than " + MAX_STACK_SIZE +
                    " entries");
        }
    }

    /**
     * Returns the stack used by this execution context.
     * @return the stack
     */
    public Stack<Object> getStack()
    {
        return this.stack;
    }

    /**
     * Returns the operator set used by this execution context.
     * @return the operator set
     */
    public Operators getOperators()
    {
        return this.operators;
    }

    /**
     * Pops a number (int or real) from the stack. If it's neither data type, a
     * ClassCastException is thrown.
     * @return the number
     */
    public Number popNumber()
    {
        return (Number)stack.pop();
    }

    /**
     * Pops a value of type int from the stack. If the value is not of type int, a
     * ClassCastException is thrown.
     * @return the int value
     */
    public int popInt()
    {
        return (Integer) stack.pop();
    }

    /**
     * Pops a number from the stack and returns it as a real value. If the value is not of a
     * numeric type, a ClassCastException is thrown.
     * @return the real value
     */
    public float popReal()
    {
        return ((Number)stack.pop()).floatValue();
    }

}
