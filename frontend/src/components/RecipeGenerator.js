import React, { useState } from "react";
import { authFetch } from '../auth';
import { renderMarkdown } from "../utils/markdown";

function RecipeGenerator() {
    const [ingredients, setIngredients] = useState('');
    const [cuisine, setCuisine] = useState('');
    const [dietaryRestrictions, setDietaryRestrictions] = useState('');
    const [recipe, setRecipe] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState('');

    const createRecipe = async () => {
        if (!ingredients.trim() || isLoading) return;

        setIsLoading(true);
        setError('');
        setRecipe('');
        try {
            const params = new URLSearchParams({
                ingredients,
                cuisine: cuisine.trim() || 'any',
                dietaryRestrictions: dietaryRestrictions.trim(),
            });
            const response = await authFetch(`/recipe-creator?${params.toString()}`);
            if (!response.ok) {
                throw new Error(`Server responded with ${response.status}`);
            }
            const data = await response.text();
            setRecipe(data);
        } catch (err) {
            console.error("Error generating recipe: ", err);
            setError("Couldn't generate a recipe. Please check the backend is running and try again.");
        } finally {
            setIsLoading(false);
        }
    };

    return (
        <div className="panel">
            <div className="panel-header">
                <h2>Recipe Generator</h2>
                <p className="panel-subtitle">Tell it what you've got, and it'll turn it into a recipe.</p>
            </div>

            <div className="field-stack">
                <input
                    type="text"
                    value={ingredients}
                    onChange={(e) => setIngredients(e.target.value)}
                    aria-label="Ingredients"
                    placeholder="Ingredients (comma separated) *"
                    disabled={isLoading}
                />
                <input
                    type="text"
                    value={cuisine}
                    onChange={(e) => setCuisine(e.target.value)}
                    aria-label="Cuisine type"
                    placeholder="Cuisine type (e.g. Italian, Thai...)"
                    disabled={isLoading}
                />
                <input
                    type="text"
                    value={dietaryRestrictions}
                    onChange={(e) => setDietaryRestrictions(e.target.value)}
                    aria-label="Dietary restrictions"
                    placeholder="Dietary restrictions (optional)"
                    disabled={isLoading}
                />
                <button
                    className="primary-btn full-width"
                    onClick={createRecipe}
                    disabled={isLoading || !ingredients.trim()}
                >
                    {isLoading ? 'Creating recipe…' : 'Create Recipe'}
                </button>
            </div>

            {error && <div className="error-banner" role="alert">{error}</div>}

            {(recipe || isLoading) && (
                <div className="output-card" aria-live="polite">
                    {isLoading && !recipe ? (
                        <p className="placeholder-text">Cooking up something good...</p>
                    ) : (
                        <div
                            className="recipe-text"
                            dangerouslySetInnerHTML={{ __html: renderMarkdown(recipe) }}
                        />
                    )}
                </div>
            )}
        </div>
    );
}

export default RecipeGenerator;
